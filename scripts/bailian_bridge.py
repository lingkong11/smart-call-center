#!/usr/bin/env python3
"""Protocol bridge between the call center's simplified ASR/TTS WS contract and
Alibaba Cloud Model Studio (Bailian) Fun-ASR-Realtime / CosyVoice WebSocket APIs.

Why this exists:
  - Java WsAsrClient sends raw 8 kHz s16le mono 20 ms PCM binary frames and
    {"type":"finish"}; expects JSON {"text":..., "is_final":...}.
  - Java WsTtsClient sends {"type":"synthesize","text":...,"voice":...} with
    optional Authorization: Bearer <TTS_TOKEN>; expects base64 {"audio":...}
    frames of exactly 320 bytes (20 ms @ 8 kHz s16le mono) throttled at 20 ms,
    ending with {"done":true}.
  - Bailian uses run-task / task-started / continue-task / finish-task /
    task-finished events and delivers audio as raw binary frames.

Both sides match on 8 kHz s16le mono PCM, so no resampling is needed.
"""

import asyncio
import base64
import json
import logging
import os
import uuid

import websockets
from websockets.exceptions import ConnectionClosed

LOG = logging.getLogger("bailian-bridge")
logging.basicConfig(level=logging.INFO, format="%(asctime)s %(levelname)s %(message)s")

FRAME_BYTES = 320          # 20 ms @ 8000 Hz, 16-bit, mono
SAMPLE_RATE = 8000
FRAME_SECONDS = 0.02

API_KEY = os.environ.get("DASHSCOPE_API_KEY", "").strip()
WORKSPACE_ID = os.environ.get("DASHSCOPE_WORKSPACE_ID", "").strip()
WS_URL = os.environ.get("DASHSCOPE_WS_URL", "").strip()
ASR_MODEL = os.environ.get("ASR_MODEL", "fun-asr-flash-8k-realtime").strip()
TTS_MODEL = os.environ.get("TTS_MODEL", "cosyvoice-v3-flash").strip()
TTS_VOICE = os.environ.get("TTS_VOICE", "longanyang").strip()
TTS_TOKEN = os.environ.get("TTS_TOKEN", "").strip()
MAX_SENTENCE_SILENCE = int(os.environ.get("ASR_MAX_SENTENCE_SILENCE", "600"))
BRIDGE_HOST = os.environ.get("BRIDGE_HOST", "0.0.0.0").strip()
BRIDGE_PORT = int(os.environ.get("BRIDGE_PORT", "8765"))


def upstream_url() -> str:
    if WS_URL:
        return WS_URL
    if WORKSPACE_ID:
        return f"wss://{WORKSPACE_ID}.cn-beijing.maas.aliyuncs.com/api-ws/v1/inference"
    raise RuntimeError("Set DASHSCOPE_WS_URL or DASHSCOPE_WORKSPACE_ID")


def connect_headers() -> dict:
    if not API_KEY:
        raise RuntimeError("Set DASHSCOPE_API_KEY")
    return {"Authorization": f"Bearer {API_KEY}"}


def event(action: str, task_id: str, payload: dict) -> str:
    return json.dumps({
        "header": {"action": action, "task_id": task_id, "streaming": "duplex"},
        "payload": payload,
    }, ensure_ascii=False)


def asr_run_task(task_id: str) -> str:
    return event("run-task", task_id, {
        "task_group": "audio",
        "task": "asr",
        "function": "recognition",
        "model": ASR_MODEL,
        "parameters": {
            "format": "pcm",
            "sample_rate": SAMPLE_RATE,
            "max_sentence_silence": MAX_SENTENCE_SILENCE,
        },
        "input": {},
    })


def tts_run_task(task_id: str, voice: str) -> str:
    return event("run-task", task_id, {
        "task_group": "audio",
        "task": "tts",
        "function": "SpeechSynthesizer",
        "model": TTS_MODEL,
        "parameters": {
            "text_type": "PlainText",
            "voice": voice,
            "format": "pcm",
            "sample_rate": SAMPLE_RATE,
        },
        "input": {},
    })


async def wait_started(up, task_id: str, timeout: float = 10.0) -> bool:
    """Consume events until task-started; buffer binary frames (should be none)."""
    deadline = asyncio.get_running_loop().time() + timeout
    while True:
        remaining = deadline - asyncio.get_running_loop().time()
        if remaining <= 0:
            return False
        try:
            raw = await asyncio.wait_for(up.recv(), timeout=remaining)
        except asyncio.TimeoutError:
            return False
        if isinstance(raw, bytes):
            continue
        try:
            msg = json.loads(raw)
        except ValueError:
            continue
        header = msg.get("header", {})
        if header.get("event") == "task-started":
            LOG.info("[%s] upstream task-started", task_id)
            return True
        if header.get("event") == "task-failed":
            LOG.error("[%s] upstream task-failed: %s", task_id, header.get("error_message"))
            return False


async def handle_asr(ws, path=None):
    """Bridge Java ASR client -> Bailian Fun-ASR-Realtime."""
    task_id = str(uuid.uuid4())
    started = asyncio.Event()
    failed = asyncio.Event()
    pending = asyncio.Queue()

    headers = connect_headers()
    url = upstream_url()
    LOG.info("[%s] ASR start model=%s url=%s", task_id, ASR_MODEL, url)

    async with websockets.connect(url, extra_headers=headers, open_timeout=10) as up:
        await up.send(asr_run_task(task_id))

        async def pump_pending():
            while True:
                chunk = await pending.get()
                try:
                    await up.send(chunk)
                finally:
                    pending.task_done()

        async def upstream_reader():
            try:
                async for raw in up:
                    if isinstance(raw, bytes):
                        continue
                    try:
                        msg = json.loads(raw)
                    except ValueError:
                        continue
                    header = msg.get("header", {})
                    evt = header.get("event")
                    if evt == "task-started":
                        started.set()
                    elif evt == "result-generated":
                        sentence = msg.get("payload", {}).get("output", {}).get("sentence", {})
                        if sentence.get("heartbeat"):
                            continue
                        text = sentence.get("text", "")
                        if not text:
                            continue
                        out = {"text": text, "is_final": bool(sentence.get("sentence_end", False))}
                        await ws.send(json.dumps(out, ensure_ascii=False))
                    elif evt == "task-failed":
                        LOG.error("[%s] ASR task-failed: %s", task_id, header.get("error_message"))
                        failed.set()
                        return
                    elif evt == "task-finished":
                        LOG.info("[%s] ASR task-finished", task_id)
                        return
            except ConnectionClosed:
                LOG.info("[%s] ASR upstream closed", task_id)
            finally:
                failed.set()

        reader = asyncio.create_task(upstream_reader())
        pump = asyncio.create_task(pump_pending())

        try:
            await asyncio.wait_for(started.wait(), timeout=10.0)
        except asyncio.TimeoutError:
            LOG.error("[%s] ASR task-started timeout", task_id)
            reader.cancel()
            pump.cancel()
            await ws.close(code=1011, reason="ASR task-started timeout")
            return

        try:
            async for raw in ws:
                if isinstance(raw, bytes):
                    await pending.put(raw)
                else:
                    try:
                        req = json.loads(raw)
                    except ValueError:
                        continue
                    if req.get("type") == "finish":
                        LOG.info("[%s] ASR finish requested", task_id)
                        try:
                            await asyncio.wait_for(pending.join(), timeout=5.0)
                        except asyncio.TimeoutError:
                            LOG.warning("[%s] ASR pending PCM flush timeout", task_id)
                        await up.send(event("finish-task", task_id, {"input": {}}))
                        break
        except ConnectionClosed:
            LOG.info("[%s] ASR downstream closed (barge-in or hangup)", task_id)
        except Exception as exc:
            LOG.warning("[%s] ASR downstream error: %s", task_id, exc)

        # Drain buffered PCM already queued before finish, then wait for upstream.
        try:
            await asyncio.wait_for(reader, timeout=10.0)
        except asyncio.TimeoutError:
            LOG.warning("[%s] ASR upstream finish timeout", task_id)
        pump.cancel()
        try:
            await ws.close()
        except Exception:
            pass


async def synthesize_one(ws, req: dict):
    task_id = str(uuid.uuid4())
    text = req.get("text", "")
    voice = req.get("voice", "")
    if not voice or voice == "default":
        voice = TTS_VOICE
    headers = connect_headers()
    url = upstream_url()
    LOG.info("[%s] TTS start model=%s voice=%s text=%s", task_id, TTS_MODEL, voice, text)

    buffer = bytearray()
    done = asyncio.Event()
    failed = asyncio.Event()

    async with websockets.connect(url, extra_headers=headers, open_timeout=10) as up:
        await up.send(tts_run_task(task_id, voice))
        if not await wait_started(up, task_id):
            await ws.send(json.dumps({"done": True}))
            return

        await up.send(event("continue-task", task_id, {"input": {"text": text}}))
        await up.send(event("finish-task", task_id, {"input": {}}))

        async def upstream_reader():
            try:
                async for raw in up:
                    if isinstance(raw, bytes):
                        buffer.extend(raw)
                        continue
                    try:
                        msg = json.loads(raw)
                    except ValueError:
                        continue
                    header = msg.get("header", {})
                    evt = header.get("event")
                    if evt == "task-finished":
                        LOG.info("[%s] TTS task-finished bytes=%d", task_id, len(buffer))
                        done.set()
                        return
                    if evt == "task-failed":
                        LOG.error("[%s] TTS task-failed: %s", task_id, header.get("error_message"))
                        failed.set()
                        return
            except ConnectionClosed:
                LOG.info("[%s] TTS upstream closed", task_id)
            finally:
                done.set()

        reader = asyncio.create_task(upstream_reader())
        sent = 0
        try:
            while not done.is_set() and not failed.is_set():
                while len(buffer) >= FRAME_BYTES:
                    frame = bytes(buffer[:FRAME_BYTES])
                    del buffer[:FRAME_BYTES]
                    await ws.send(json.dumps({"audio": base64.b64encode(frame).decode("ascii")}))
                    sent += 1
                    # 20 ms pacing prevents overflowing Java's 50-frame PlaybackQueue.
                    await asyncio.sleep(FRAME_SECONDS)
                if done.is_set():
                    break
                await asyncio.sleep(0.01)
            # Flush remaining full frames generated after the loop exited.
            while len(buffer) >= FRAME_BYTES:
                frame = bytes(buffer[:FRAME_BYTES])
                del buffer[:FRAME_BYTES]
                await ws.send(json.dumps({"audio": base64.b64encode(frame).decode("ascii")}))
                sent += 1
                await asyncio.sleep(FRAME_SECONDS)
            tail = bytes(buffer)
            if tail:
                tail = tail.ljust(FRAME_BYTES, b"\x00")
                await ws.send(json.dumps({"audio": base64.b64encode(tail).decode("ascii")}))
                sent += 1
            LOG.info("[%s] TTS frames=%d duration_s=%.2f", task_id, sent, sent * FRAME_SECONDS)
            await ws.send(json.dumps({"done": True}))
            await asyncio.wait_for(reader, timeout=5.0)
        finally:
            if not reader.done():
                reader.cancel()


async def handle_tts(ws, path=None):
    """Bridge Java TTS client -> Bailian CosyVoice."""
    if TTS_TOKEN:
        req = getattr(ws, "request", None)
        headers = req.headers if req is not None else getattr(ws, "request_headers", {})
        auth = next((v for k, v in headers.items() if k.lower() == "authorization"), "")
        if auth != f"Bearer {TTS_TOKEN}":
            LOG.warning("TTS unauthorized handshake from %s", ws.remote_address)
            await ws.close(code=1008, reason="unauthorized")
            return
    try:
        async for raw in ws:
            if isinstance(raw, bytes):
                continue
            try:
                req = json.loads(raw)
            except ValueError:
                continue
            if req.get("type") == "synthesize":
                await synthesize_one(ws, req)
                return
    except ConnectionClosed:
        pass
    finally:
        try:
            await ws.close()
        except Exception:
            pass


async def dispatch(ws, path=None):
    if path is None:
        req = getattr(ws, "request", None)
        path = req.path if req is not None else getattr(ws, "path", "")
    if path == "/asr":
        await handle_asr(ws, path)
    elif path == "/tts":
        await handle_tts(ws, path)
    else:
        await ws.close(code=1008, reason="unknown path")


async def main():
    if not API_KEY or not (WS_URL or WORKSPACE_ID):
        LOG.error("Missing DASHSCOPE_API_KEY or DASHSCOPE_WORKSPACE_ID / DASHSCOPE_WS_URL")
        raise SystemExit(1)
    LOG.info("Bridge listening on %s:%d (/asr, /tts)", BRIDGE_HOST, BRIDGE_PORT)
    async with websockets.serve(dispatch, BRIDGE_HOST, BRIDGE_PORT, max_size=None):
        await asyncio.Future()


if __name__ == "__main__":
    asyncio.run(main())
