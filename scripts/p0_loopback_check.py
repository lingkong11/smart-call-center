#!/usr/bin/env python3
"""P0 loopback check without a softphone.

Registers extension 1001 to FreeSWITCH, dials the AI extension 1000, verifies
SIP 200 OK + RTP media, and checks that the 440 Hz tone synthesized by Java
arrives over the full mod_audio_fork WebSocket -> FreeSWITCH -> RTP path.

Uses only the Python standard library. Example:
    python scripts/p0_loopback_check.py --host 192.168.31.22 --listen-ip 192.168.31.22
"""

import argparse
import hashlib
import json
import math
import os
import random
import re
import socket
import struct
import sys
import time

ULAW_BIAS = 132
ULAW_CLIP = 32635
ULAW_EXP_LUT = [0, 0, 1, 1, 2, 2, 2, 2, 3, 3, 3, 3, 3, 3, 3, 3]
ULAW_MANT_LUT = [0, 1, 2, 3, 4, 4, 5, 5, 6, 6, 7, 7, 8, 8, 9, 9]

ALAW_EXP_LUT = [1, 1, 2, 2, 3, 3, 3, 3, 4, 4, 4, 4, 5, 5, 5, 5,
                6, 6, 6, 6, 6, 6, 6, 6, 7, 7, 7, 7, 7, 7, 7, 7]
ALAW_MANT_LUT = [0, 1, 2, 3, 4, 5, 6, 7, 7, 8, 9, 10, 11, 12, 13, 14]


def ulaw_to_linear(u):
    u = (~u) & 0xFF
    sign = u & 0x80
    exponent = (u >> 4) & 0x07
    mantissa = u & 0x0F
    sample = ((mantissa << 3) + ULAW_BIAS) << exponent
    sample -= ULAW_BIAS
    return -sample if sign else sample


def alaw_to_linear(a):
    a ^= 0x55
    sign = a & 0x80
    exponent = (a >> 4) & 0x07
    mantissa = a & 0x0F
    sample = (ALAW_MANT_LUT[mantissa] << 4) + ALAW_EXP_LUT[exponent] + 0x1D
    sample >>= 1
    return -sample if sign else sample


def linear_to_ulaw(sample):
    sign = 0x80 if sample < 0 else 0
    sample = min(abs(sample), ULAW_CLIP) + ULAW_BIAS
    exponent = 7
    while exponent > 0 and not (sample & 0x4000):
        sample <<= 1
        exponent -= 1
    mantissa = (sample >> 7) & 0x0F
    u = sign | ((7 - exponent) << 4) | mantissa
    return (~u) & 0xFF


def goertzel_power(samples, freq, rate):
    n = len(samples)
    coeff = 2.0 * math.cos(2.0 * math.pi * freq / rate)
    s0 = s1 = s2 = 0.0
    for x in samples:
        s0 = x + coeff * s1 - s2
        s2, s1 = s1, s0
    return s1 * s1 + s2 * s2 - coeff * s1 * s2


def md5(text):
    return hashlib.md5(text.encode("utf-8")).hexdigest()


def parse_auth(header):
    fields = dict(re.findall(r'(\w+)\s*=\s*"([^"]*)"', header))
    qop = re.search(r'qop=([^,\s]+)', header)
    if qop:
        fields["qop"] = qop.group(1).strip()
    return fields


def digest_response(method, uri, user, password, auth, nc, cnonce):
    realm = auth.get("realm", "")
    nonce = auth.get("nonce", "")
    ha1 = md5(f"{user}:{realm}:{password}")
    ha2 = md5(f"{method}:{uri}")
    qop = auth.get("qop", "auth")
    if qop and "auth" in qop:
        return md5(f"{ha1}:{nonce}:{nc}:{cnonce}:auth:{ha2}")
    return md5(f"{ha1}:{nonce}:{ha2}")


def sip_message(first_line, headers, body=""):
    lines = [first_line] + [f"{k}: {v}" for k, v in headers.items()]
    if body:
        lines.append("Content-Length: " + str(len(body.encode("utf-8"))))
    return "\r\n".join(lines) + "\r\n\r\n" + body


def recv_sip(sock, timeout=10.0):
    """Read one complete SIP message (headers + Content-Length body)."""
    buf = b""
    deadline = time.time() + timeout
    sock.settimeout(max(0.1, deadline - time.time()))
    while b"\r\n\r\n" not in buf:
        chunk = sock.recv(4096)
        if not chunk:
            return None
        buf += chunk
        if time.time() > deadline:
            return None
    head, rest = buf.split(b"\r\n\r\n", 1)
    text = head.decode("utf-8", errors="replace")
    m = re.search(r"Content-Length:\s*(\d+)", text, re.I)
    length = int(m.group(1)) if m else 0
    while len(rest) < length:
        sock.settimeout(max(0.1, deadline - time.time()))
        chunk = sock.recv(4096)
        if not chunk:
            break
        rest += chunk
    return text, rest[:length].decode("utf-8", errors="replace")


def parse_sdp_body(body):
    ip = None
    port = None
    payload = 0
    for line in body.splitlines():
        if line.startswith("c=IN IP4 "):
            ip = line.split()[2]
        elif line.startswith("m=audio "):
            parts = line.split()
            port = int(parts[1])
            if parts[2] == "RTP/AVP":
                payload = int(parts[3])
    return ip, port, payload


def main():
    parser = argparse.ArgumentParser(description="P0 SIP/RTP loopback self-check")
    parser.add_argument("--host", default=os.environ.get("EXT_SIP_IP", "192.168.31.22"))
    parser.add_argument("--listen-ip", default=None)
    parser.add_argument("--ext", default="1001")
    parser.add_argument("--password", default="1001")
    parser.add_argument("--target", default="1000")
    parser.add_argument("--duration", type=float, default=3.0)
    args = parser.parse_args()

    listen_ip = args.listen_ip or args.host
    local_tag = "p0-" + str(random.randrange(100000, 999999))
    cnonce = md5(str(time.time()) + local_tag)[:16]
    call_id = f"{local_tag}@{listen_ip}"
    result = {"host": args.host, "extension": args.ext, "target": args.target}

    sip = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    sip.bind(("0.0.0.0", 0))
    sip_port = sip.getsockname()[1]
    fs = (args.host, 5060)
    contact = f"<sip:{args.ext}@{listen_ip}:{sip_port}>"

    def send(method, uri, to, extra=None, body="", auth=None, nc="00000001", cseq=1):
        headers = {
            "Via": f"SIP/2.0/UDP {listen_ip}:{sip_port};branch=z9hG4bK{local_tag}{cseq};rport",
            "From": f"<sip:{args.ext}@{args.host}>;tag={local_tag}",
            "To": to,
            "Call-ID": call_id,
            "CSeq": f"{cseq} {method}",
            "Contact": contact,
            "Max-Forwards": "70",
        }
        if method == "INVITE":
            headers["Content-Type"] = "application/sdp"
        if extra:
            headers.update(extra)
        if auth:
            resp = digest_response(method, uri, args.ext, args.password, auth, nc, cnonce)
            headers["Authorization"] = (
                f'Digest username="{args.ext}", realm="{auth.get("realm", "")}", '
                f'nonce="{auth.get("nonce", "")}", uri="{uri}", response="{resp}", '
                f'algorithm=MD5, qop=auth, nc={nc}, cnonce="{cnonce}"'
            )
        sip.sendto(sip_message(f"{method} {uri} SIP/2.0", headers, body).encode("utf-8"), fs)

    rtp = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    rtp.bind(("0.0.0.0", 0))
    rtp_port = rtp.getsockname()[1]
    sdp = "\r\n".join([
        "v=0",
        f"o={args.ext} 1 1 IN IP4 {listen_ip}",
        "s=P0 Loopback Check",
        f"c=IN IP4 {listen_ip}",
        "t=0 0",
        f"m=audio {rtp_port} RTP/AVP 0",
        "a=rtpmap:0 PCMU/8000",
        "a=sendrecv",
        "",
    ])

    try:
        # 1. REGISTER (with Digest auth challenge)
        register_uri = f"sip:{args.host}:5060"
        send("REGISTER", register_uri, f"<sip:{args.ext}@{args.host}>",
             extra={"Expires": "60"}, cseq=1)
        msg = recv_sip(sip, 8)
        if not msg:
            raise RuntimeError("No REGISTER response")
        status = int(msg[0].split()[1])
        auth = None
        if status == 401:
            auth = parse_auth(msg[0].split("WWW-Authenticate: ", 1)[1].splitlines()[0])
            send("REGISTER", register_uri, f"<sip:{args.ext}@{args.host}>",
                 extra={"Expires": "60"}, auth=auth, nc="00000001", cseq=2)
            msg = recv_sip(sip, 8)
            if not msg:
                raise RuntimeError("No authenticated REGISTER response")
            status = int(msg[0].split()[1])
        result["register_status"] = status
        if status != 200:
            raise RuntimeError(f"REGISTER failed: {status}")

        # 2. INVITE AI extension
        invite_uri = f"sip:{args.target}@{args.host}:5060"
        invite_cseq = 3
        send("INVITE", invite_uri, f"<sip:{args.target}@{args.host}>", body=sdp,
             auth=auth, nc="00000002", cseq=invite_cseq)
        deadline = time.time() + 15
        sdp_answer = None
        remote = None
        while time.time() < deadline:
            msg = recv_sip(sip, max(0.2, deadline - time.time()))
            if not msg:
                break
            status = int(msg[0].split()[1])
            if status == 401:
                auth = parse_auth(msg[0].split("WWW-Authenticate: ", 1)[1].splitlines()[0])
                invite_cseq += 1
                send("INVITE", invite_uri, f"<sip:{args.target}@{args.host}>", body=sdp,
                     auth=auth, nc="00000003", cseq=invite_cseq)
                continue
            if 100 <= status < 200:
                result["provisional"] = status
                continue
            result["invite_status"] = status
            if status == 200:
                sdp_answer = msg[1]
                break
            raise RuntimeError(f"INVITE failed: {status}")

        if sdp_answer is None:
            raise RuntimeError("No 200 OK for INVITE")
        r_ip, r_port, payload = parse_sdp_body(sdp_answer)
        if not r_ip or not r_port:
            raise RuntimeError("Invalid SDP answer")
        remote = (r_ip, r_port)
        result["remote_rtp"] = f"{r_ip}:{r_port}"
        result["payload_type"] = payload

        # 3. ACK
        ack_headers = {
            # ACK must reuse the INVITE Via branch to match the SIP transaction.
            "Via": f"SIP/2.0/UDP {listen_ip}:{sip_port};branch=z9hG4bK{local_tag}{invite_cseq};rport",
            "From": f"<sip:{args.ext}@{args.host}>;tag={local_tag}",
            "To": re.search(r"^To:\s*(.+)$", msg[0], re.M).group(1),
            "Call-ID": call_id,
            "CSeq": f"{invite_cseq} ACK",
            "Contact": contact,
        }
        sip.sendto(sip_message(f"ACK {invite_uri} SIP/2.0", ack_headers).encode("utf-8"), fs)

        # 4. Receive RTP while sending silence (20 ms packets)
        rtp.settimeout(0.05)
        start = time.time()
        seq = 1
        timestamp = 0
        packets = 0
        pcm_samples = []
        while time.time() - start < args.duration:
            # Send one 20 ms upstream RTP frame of silence
            silence = bytes([0xFF] * 160)
            rtp.sendto(struct.pack("!BBHII", 0x80, payload, seq, timestamp, 1) + silence, remote)
            seq += 1
            timestamp += 160
            try:
                data, _ = rtp.recvfrom(2048)
                if len(data) < 12:
                    continue
                pt = data[1] & 0x7F
                payload_bytes = data[12:]
                if pt == 0:
                    samples = [ulaw_to_linear(b) for b in payload_bytes]
                elif pt == 8:
                    samples = [alaw_to_linear(b) for b in payload_bytes]
                else:
                    continue
                packets += 1
                pcm_samples.extend(samples)
            except socket.timeout:
                continue
            time.sleep(0.02)

        rms = math.sqrt(sum(s * s for s in pcm_samples) / max(1, len(pcm_samples)))
        # Scan 40 ms windows: the 440 Hz greeting tone is short and may arrive
        # after the first few RTP packets (WS handshake + prebuffer).
        tone = 0.0
        window = 320
        for offset in range(0, max(0, len(pcm_samples) - window), window):
            seg = pcm_samples[offset:offset + window]
            total = goertzel_power(seg, 440, 8000)
            ref = goertzel_power(seg, 1200, 8000) + goertzel_power(seg, 2400, 8000) + 1.0
            tone = max(tone, total / ref)
        result["rtp_packets"] = packets
        result["pcm_samples"] = len(pcm_samples)
        result["rms"] = round(rms, 1)
        result["tone_440_over_other"] = round(tone, 2)
        result["tone_detected"] = packets > 10 and rms > 300 and tone > 3.0

        # 5. BYE
        bye_headers = {
            "Via": f"SIP/2.0/UDP {listen_ip}:{sip_port};branch=z9hG4bK{local_tag}bye;rport",
            "From": f"<sip:{args.ext}@{args.host}>;tag={local_tag}",
            "To": re.search(r"^To:\s*(.+)$", msg[0], re.M).group(1),
            "Call-ID": call_id,
            "CSeq": "4 BYE",
            "Contact": contact,
        }
        sip.sendto(sip_message(f"BYE {invite_uri} SIP/2.0", bye_headers).encode("utf-8"), fs)
        result["bye_sent"] = True
        result["passed"] = result.get("register_status") == 200 and result.get("invite_status") == 200 and result["tone_detected"]
        print(json.dumps(result, ensure_ascii=False, indent=2))
        return 0 if result["passed"] else 1
    except Exception as exc:
        result["error"] = str(exc)
        result["passed"] = False
        print(json.dumps(result, ensure_ascii=False, indent=2))
        return 1
    finally:
        sip.close()
        rtp.close()


if __name__ == "__main__":
    sys.exit(main())
