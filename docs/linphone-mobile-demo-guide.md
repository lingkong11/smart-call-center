# 手机 Linphone 接入本地 Docker 通话演示操作手册

> 适用对象：Smart Call Center（MVP）本地 Docker 部署 + 手机安装 Linphone，同一 WiFi 下演示真实 SIP 呼入、外呼、打断、转人工与页面实时监控。
> 手册基于本机实测环境编写；文中 `192.168.31.22` 为当前电脑 WLAN 的局域网 IP，换网络后请整体替换为本机当前 IP。

---

## 0. 结论速览

**可以完成通话演示**，而且手机与 FreeSWITCH 之间是**真实 SIP 信令 + 真实 RTP 媒体**，不是模拟。但要注意两层边界：

| 维度 | 当前状态 | 说明 |
| --- | --- | --- |
| 手机注册到 FreeSWITCH | 已具备条件 | `EXT_SIP_IP` / `EXT_RTP_IP` 已指向 `192.168.31.22`；端口 `5060/udp`、`10000-10064/udp` 已发布；三容器运行正常 |
| 手机拨 `1000` 通话、页面外呼手机 | 已具备条件 | 只需手机端按第 2、3 节配置 Linphone |
| 听到真实 AI 语音对话 | **还需配置** | 当前 `/api/health/doctor` 返回 `modelConfigured:false, aiMode:offline-fallback`，离线模式已内置预录音人声（替换原 440 Hz 蜂鸣），但没有语义对话；需按第 7 节配置 ASR/LLM/TTS 凭证 |
| 拨打真实手机号 | 不支持 | MVP 仅在本地分机 `1000`/`1001`/`1002` 闭环，无运营商 SIP 中继与号码 |

**当前环境实测基线（2026-12-31）**

```text
宿主机 WLAN IPv4:      192.168.31.22/24
容器状态:              app / freeswitch / mysql 均 Up，freeswitch 与 mysql healthy
FreeSWITCH ext_sip_ip: 192.168.31.22
FreeSWITCH ext_rtp_ip: 192.168.31.22
发布端口:              0.0.0.0:5060/tcp+udp, 0.0.0.0:8021/tcp, 0.0.0.0:10000-10064/udp, 0.0.0.0:8080/tcp
/app/health/doctor:    eslConnected=true, mysql=OK, audioProtocol=binary, modelConfigured=false, aiMode=offline-fallback
Windows 防火墙:        Docker Desktop Backend 已放行 TCP/UDP 入站；WLAN 当前为「公用」网络
```

---

## 1. 网络与端口清单

```text
手机 Linphone (192.168.31.x)  ──WiFi──  电脑 (192.168.31.22)
                                            │ Docker Desktop 端口映射
                                            ├─ UDP/TCP 5060  → freeswitch:5060  (SIP 注册/信令)
                                            ├─ UDP 10000-10064 → freeswitch     (RTP 音频)
                                            └─ TCP 8080      → app:8080         (操作与配置页面)
```

| 端口 | 协议 | 方向 | 用途 | 是否必须 |
| --- | --- | --- | --- | --- |
| 5060 | UDP（可选 TCP） | 手机 → 电脑 | SIP REGISTER / INVITE / BYE | 必须 |
| 10000–10064 | UDP | 电脑 ↔ 手机 | RTP 语音流（SDP 中通告 `192.168.31.22`） | 必须（否则能振铃无声音） |
| 8080 | TCP | 手机/电脑 → 电脑 | 操作面板、SSE 实时字幕、配置接口 | 演示必须 |
| 8021 | TCP | 宿主机 → freeswitch | ESL 控制面（Java 容器内部也走此口） | 手机不需要 |
| 3306 | TCP | 仅容器内部 | MySQL | 手机/外部不需要 |

**不需要**：公网 IP、域名、STUN/TURN 服务器、路由器端口转发、运营商线路。
**需要**：手机与电脑在同一局域网且路由器**未开启 AP 隔离 / WiFi 隔离 / 访客网络隔离**。

---

## 2. 分机账号与拨号规则

分机定义来自 `freeswitch/conf/directory/default/*.xml`，密码与分机号相同：

| 分机 | 密码 | 角色 | 用法 |
| --- | --- | --- | --- |
| `1000` | `1000` | AI 客服（dialplan 自动应答） | **手机拨打的目标号码**，不用于注册 |
| `1001` | `1001` | 主叫用户 / 被叫手机 | **Linphone 注册此分机**；页面外呼也填 `1001` |
| `1002` | `1002` | 人工坐席 | 演示「转人工」时需第二个软电话/第二台设备注册 |

| 项目 | 值 |
| --- | --- |
| 注册域（Domain / Realm） | `192.168.31.22` |
| SIP 代理（Proxy） | `sip:192.168.31.22:5060;transport=udp` |
| 传输 | UDP（明文，不启用 TLS/SRTP） |
| 呼入 AI | 手机 `1001` 拨 `1000` |
| 页面外呼 | 页面「被叫分机」填 `1001` |
| 转人工 | 通话中说「转人工」或按 DTMF 键 `9`（默认 `DTMF_TRANSFER_DIGIT=9`）桥接到 `1002` |
| 静默超时 | 30 秒无语音自动挂断（`SILENCE_TIMEOUT_SECONDS=30`） |

---

## 3. 第 0 步：电脑端就绪检查（每次演示前执行）

以下命令在 Git Bash 中于项目根目录 `E:/workspace/smart-call-center` 执行。

```bash
# 1) 确认三容器运行
docker compose ps

# 2) 确认应用与 FreeSWITCH 健康
curl -fsS http://localhost:8080/actuator/health
curl -fsS http://localhost:8080/api/health/doctor

# 3) 一键自检（含 ESL、mod_audio_fork、分机注册）
bash scripts/doctor.sh

# 4) 核对 FreeSWITCH 对外 SIP/RTP 地址（应等于电脑 WLAN IP）
docker compose exec freeswitch fs_cli -x "sofia status profile internal" | grep -E "Ext-SIP-IP|Ext-RTP-IP"

# 5) 查看电脑当前 WLAN IP（PowerShell）
#    Get-NetIPAddress -AddressFamily IPv4 | Where-Object {$_.InterfaceAlias -eq 'WLAN'}
```

**判定**：`doctor` 中 `eslConnected=true`、`mysql=OK`、`audioProtocol=binary`，且 `Ext-SIP-IP` / `Ext-RTP-IP` 等于手机能访问的电脑 IP，即可进入下一步。

### 若换了 WiFi / 电脑 IP 发生变化

`freeswitch/conf/entrypoint.sh` 只在**容器创建时**把 `.env` 中的 `EXT_SIP_IP` / `EXT_RTP_IP` 渲染进 `vars.xml` 与 `internal.xml`，单纯 `restart` 不会生效，必须重建容器：

1. 编辑 `.env`，把 `EXT_SIP_IP`、`EXT_RTP_IP` 改为新的本机 WLAN IP（两者相同）；
2. 重建 FreeSWITCH 容器：

```bash
docker compose up -d --force-recreate freeswitch
```

3. 重新执行上面第 4 条命令确认地址已更新；
4. 手机 Linphone 中把「域」和「SIP 代理」同步改成新 IP，重新注册。

### Windows 防火墙与路由器

- 本机已存在 `Docker Desktop Backend` 入站放行规则（TCP/UDP Any），一般无需额外改防火墙。
- 若安装过第三方安全软件或把 WLAN 切到「公用」后仍注册失败，可在「Windows Defender 防火墙 → 入站规则」放行 UDP 5060 与 UDP 10000–10064，或把 WLAN 网络类别改为「专用」。
- 确认路由器未开启「AP 隔离 / WiFi 隔离 / 访客网络」，手机能 `ping 192.168.31.22`。

---

## 4. 第 1 步：安装 Linphone

- Android：Google Play / 官网 <https://www.linphone.org/> 下载 **Linphone**（免费版）；国内应用商店如搜不到可从官网下载 APK。
- iOS：App Store 搜索 **Linphone**。
- 首次启动授予：**麦克风**、**网络/本地网络**、**通知**权限。
- 若使用 iPhone，建议在「设置 → 无线局域网」确认 WiFi 信号稳定；演示时关闭蓝牙耳机以免路由到错误音频设备。

> 不同 Linphone 版本菜单措辞略有差异，下文以 Linphone 5.x 为准；找不到某项时可在「设置 → SIP 账户 → 高级设置」中查找。

---

## 5. 第 2 步：在 Linphone 中配置 SIP 账号

进入 **设置（Settings）→ SIP 账户（SIP Accounts）→ 添加账户（Add SIP Account）**，按表逐项填写：

| 界面字段 | 填写值 | 备注 |
| --- | --- | --- |
| 用户名（Username） | `1001` | 显示为 `1001` |
| 认证用户名（Authentication username） | `1001` | 若留空会自动取用户名，建议显式填写 |
| 密码（Password） | `1001` | FreeSWITCH 摘要认证（`accept-blind-reg=false`） |
| 域（Domain） | `192.168.31.22` | 不要加 `sip:` 前缀，不要加端口 |
| SIP 代理（SIP proxy） | `sip:192.168.31.22:5060;transport=udp` | 在「高级设置」中；**必须**指明 UDP |
| 传输（Transport） | `UDP` | 不要用 TLS / TCP |
| 注册（Register） | 开启 | 保存后应发起 REGISTER |
| 推送通知（Push notifications） | 关闭 | 局域网无推送服务器，开启会干扰注册 |
| 使用 IPv6 | 关闭 | 当前仅 IPv4 |
| STUN / TURN / ICE | 关闭或留空 | 局域网直连，启用 ICE 可能导致媒体地址错误 |

保存后账户状态应显示 **已注册 / Registered（绿色）**。

### 媒体与编解码设置（防「能振铃但没声音」）

| 设置项 | 建议值 | 位置 |
| --- | --- | --- |
| 启用视频（Enable video） | **关闭** | 设置 → 通话/视频 |
| 媒体加密（Media encryption） | **无 / None** | 设置 → 通话 → 媒体加密（不要 SRTP/ZRTP） |
| 音频编解码 | 仅保留 `PCMU (G.711u)`、`PCMA (G.711a)`（可留 G722/OPUS，但把 PCMU/PCMA 排在最前） | 设置 → 音频 → 编解码 |
| 自适应码率 / ICE | 关闭 | 设置 → 音频/高级 |
| 省电限制 | 关闭对 Linphone 的电池优化与后台限制 | 手机系统设置 → 电池 |

> 项目音频契约为 8 kHz / 16-bit / 20 ms PCM，与 G.711（PCMU/PCMA，8 kHz）天然匹配，优先选它最稳。

### 在电脑上验证手机注册成功

```bash
docker compose exec freeswitch fs_cli -x "sofia status profile internal reg"
```

应能看到 `1001@192.168.31.22` 的注册记录（Contact 为手机局域网 IP 的 `sip:1001@192.168.31.x:5060`）。若为空，见第 9 节排障。

---

## 6. 第 3 步：完整演示脚本

### 场景 A：手机呼入 AI 客服（最基础）

1. 手机 Linphone 键盘输入 `1000` → 拨打；
2. FreeSWITCH 命中 dialplan `^1000$` 自动 `answer`，Java 在 `CHANNEL_ANSWER` 事件下发 `uuid_audio_fork` 建立双向音频；
3. 手机应听到：
   - **已配置模型**：中文开场白「您好，我是智能语音助手，请问有什么可以帮您？」
   - **未配置模型（当前状态）**：内置预录音人声（`src/main/resources/audio/offline-voice.pcm`，14.24 s，8 kHz s16le mono，按 20 ms / 320 字节实时节奏推送）
4. 说话测试打断：播报过程中插话，RMS VAD 触发 `killAudio` + 清空播放队列，旧音频立即停止；
5. 挂断后在页面 `http://192.168.31.22:8080` 的「通话记录」中可看到该通 `inbound` 记录。

### 场景 B：页面外呼到手机

1. 手机浏览器打开 `http://192.168.31.22:8080`（电脑浏览器也可以）；
2. 「被叫分机」保持 `1001`，可填自定义「开场白 / 话术指令」，点 **发起外呼**；
3. 手机 Linphone 振铃 → 点接听 → 进入与呼入相同的 AI 对话循环；
4. 页面实时字幕区同步显示每轮文本、打断标记与 ASR / LLM / TTS 延迟；
5. 点「挂断」或手机端挂断结束。

### 场景 C：查订单（Function Calling，需真实模型）

配置模型后，在通话中说：**「查一下订单 20260001 到哪了」**。
Java 通过 OpenAI `tools` schema 调用 `ToolRegistry.query_order()` 直查 MySQL `orders` 表并播报结果；页面「实时字幕 / 历史轮次」会出现 `tool` 角色记录与 `tool_result_json`。

### 场景 D：转人工与挂断回切（需第二个 SIP 客户端）

1. 在第二台手机（或电脑软电话 MicroSIP / Zoiper）按同样方式注册 `1002 / 1002`；
2. 手机 `1001` 拨 `1000` 进入 AI 对话；
3. 说「转人工」或在手机键盘按 DTMF `9`；
4. `1002` 振铃并接听，双方通话；
5. `1002` 挂断后，A-leg（手机 `1001`）**不会挂断**，Java 重新挂接 `audio_fork` 并恢复原 `CallSession`，可继续提问且保留转人工前的上下文；
6. 若 `1002` 未注册，`POST /api/calls/{callId}/transfer` 返回 `409` 并即时回切 AI 会话，页面/字幕出现「坐席暂不可达，已返回 AI 会话」。

### 场景 E：数据持久化验证

```bash
curl -fsS http://localhost:8080/api/calls?page=1&size=5
curl -fsS http://localhost:8080/api/config
docker compose restart app mysql
```

重启后刷新页面，历史通话、逐轮文本与自定义配置仍在（存于 MySQL `calls` / `turns` / `app_config` 四表与 `mysql_data` volume）。

---

## 7. 第 4 步：配置真实模型（获得 AI 对话能力）

当前 `/api/health/doctor` 显示 `modelConfigured:false`、`aiMode:offline-fallback`，此时**只能验证 SIP/RTP/音频与打断链路，不会有语义对话**。离线 TTS 已内置一段预录音人声（来源 `D:/Download/[积木音色]_雷军_JM-907.mp3`），无需任何密钥即可听到真人音色；所有文本回复都播这段录音。

**更换预录音**：把任意 mp3/wav 转成 8 kHz s16le mono 覆盖 `src/main/resources/audio/offline-voice.pcm`，再执行 `mvn package -DskipTests && docker compose up -d --build app` 即可生效（如无 ffmpeg，可用 Python `imageio_ffmpeg.get_ffmpeg_exe()` 取得内置 ffmpeg）：

```bash
ffmpeg -y -i "<你的录音>.mp3" -ar 8000 -ac 1 -f s16le src/main/resources/audio/offline-voice.pcm
mvn package -DskipTests && docker compose up -d --build app
```

> 实现要点：`OfflineTtsClient` 按 20 ms 实时节奏推送 320 字节帧，避免 50 帧上限的播放队列丢帧；资源缺失时回退到 440 Hz 提示音。手机端仍可插话打断（VAD → `killAudio` + 清队列）。

要进行完整语义对话演示，需补齐三类凭证。**推荐全部使用阿里百炼**（一套 API Key 即可），LLM 直连、ASR/TTS 通过本项目自带的 `scripts/bailian_bridge.py` 桥接：

| 类别 | 参数 | 百炼对应值 |
| --- | --- | --- |
| ASR | `asr_ws_url`、`asr_token` | `ws://bailian-bridge:8765/asr` → 百炼 `fun-asr-flash-8k-realtime` |
| LLM | `llm_base_url`、`llm_api_key`、`llm_model` | `https://dashscope.aliyuncs.com/compatible-mode/v1` + API Key + `qwen-plus` |
| TTS | `tts_ws_url`、`tts_token`、`tts_voice` | `ws://bailian-bridge:8765/tts` → 百炼 `cosyvoice-v3-flash`，音色如 `longanyang` |

### 各变量用处与生效条件

| `.env` 变量 | `app_config` 键 | 作用 | 是否必填 |
| --- | --- | --- | --- |
| `ASR_WS_URL` | `asr_ws_url` | 流式 ASR WebSocket 地址 | 是（决定 `doctor.modelConfigured` 与是否切在线 ASR） |
| `ASR_TOKEN` | `asr_token` | ASR 凭证（当前 `WsAsrClient` 未实际用于握手鉴权，仅判断异常关闭） | 否（可留空） |
| `LLM_BASE_URL` | `llm_base_url` | OpenAI 兼容根地址，代码自动拼接 `/chat/completions` | 是（不填则 LLM 仍走离线规则应答） |
| `LLM_API_KEY` | `LLM_API_KEY` → `llm_api_key` | `Authorization: Bearer <key>` | 是 |
| `LLM_MODEL` | `llm_model` | 模型名，默认 `qwen-plus` | 否（有默认值） |
| `TTS_WS_URL` | `tts_ws_url` | 流式 TTS WebSocket 地址 | 是（决定 `doctor.modelConfigured` 与是否切在线 TTS） |
| `TTS_TOKEN` | `tts_token` | 作为 `Authorization: Bearer <token>` 握手头 | 视服务端要求 |
| `TTS_VOICE` | `tts_voice` | 音色名，随 `{"type":"synthesize","voice":...}` 下发 | 视服务端要求 |

> **重要实现事实（配置前必读）**
> 1. **以页面 / `PUT /api/config` 为准，`.env` 会被空值覆盖**：`src/main/resources/data.sql` 已向 `app_config` 预置 8 个空字符串模型键，`ConfigService.modelSettings()` 用 `putIfAbsent` 回填环境变量，因此键已存在（哪怕为空）时 `.env` 不生效。且应用每次启动 `INSERT IGNORE` 会补回空行。所以请通过页面或 `PUT /api/config` 写入。
> 2. **LLM 可直接对接 OpenAI 兼容端点**：如阿里云百炼 `https://dashscope.aliyuncs.com/compatible-mode/v1`（`qwen-plus`）、DeepSeek `https://api.deepseek.com/v1`（`deepseek-chat`）。
> 3. **ASR / TTS 是简化通用 WS 协议，不能直接填百炼官方 WSS 地址**：
>    - `WsAsrClient`：无鉴权握手头；上行 8 kHz s16le 二进制 20 ms PCM，结束发 `{"type":"finish"}`；下行需 JSON 文本含 `text`/`result`/`transcript` 与 `is_final`/`final`/`type:"final"`/`done`。
>    - `WsTtsClient`：握手带 `Authorization: Bearer <TTS_TOKEN>`；发 `{"type":"synthesize","text":"...","voice":"..."}`；下行需 JSON 文本含 base64 的 `audio`/`data`/`pcm`（每帧 320 字节、20 ms 节流）与 `done:true` 或 `type:"done"`；10 秒超时。
>    项目已提供 `scripts/bailian_bridge.py` 完成协议转换，见下方「阿里百炼完整配置步骤」。
> 4. `doctor.modelConfigured` 仅检查 `asr_ws_url` + `llm_api_key` + `tts_ws_url` 三项非空，不检查连通性；README 中提到的 `POST /api/config/test` 当前未实现（返回 404），请以拨测与日志为准。

### 配置步骤（推荐：页面热更新）

打开 `http://192.168.31.22:8080` →「系统配置」→「模型」分组，填入对应值并保存（写入 MySQL `app_config`，立即热生效；密钥回显 `****`，留空或保持 `****` 表示不修改）。**阿里百炼的完整取值、等价 API 调用与验证方式见下一节**。

> 容器需要能访问对应模型服务的外网 HTTPS/WSS；如果公司网络有代理或出站限制，请先确认 `app` 容器可连通模型端点。

### 阿里百炼完整配置步骤（ASR + LLM + TTS）

**第 1 步：在百炼控制台准备凭证**

1. 登录 [阿里云百炼控制台](https://bailian.console.aliyun.com/cn-beijing/model/settings/api-key)，创建/获取 **华北2（北京）** 的 API Key（`sk-` 开头）。
2. 在 [业务空间设置](https://bailian.console.aliyun.com/cn-beijing/settings/workspace) 查看 **Workspace ID**（新版 WSS 域名 `wss://{WorkspaceId}.cn-beijing.maas.aliyuncs.com/api-ws/v1/inference` 需要它）。
3. 确认已开通模型：`fun-asr-flash-8k-realtime`（8 kHz 电话场景 ASR）、`cosyvoice-v3-flash`（流式 TTS）、`qwen-plus`（LLM）。

> 这三个模型都是 8 kHz / 16-bit PCM 兼容（CosyVoice 设 `format=pcm, sample_rate=8000`），与项目音频契约完全一致，**无需重采样**。

**第 2 步：启动协议桥接容器**

在项目根目录执行（`bailian-bridge` 使用 `bailian` profile，默认 `docker compose up -d` 不会启动它）：

```bash
DASHSCOPE_API_KEY='<你的百炼APIKey>' \
DASHSCOPE_WORKSPACE_ID='<你的WorkspaceID>' \
docker compose --profile bailian up -d --build bailian-bridge
```

> **为什么用命令行内联变量，而不是写进 `.env`？**
> - `VAR=value command` 是 POSIX shell 的「单次命令环境变量」语法：只对紧随其后的 `docker compose` 进程生效，执行完即失效，不会污染当前 shell，也不会把密钥写入任何文件。Compose 的 `${DASHSCOPE_API_KEY:-}` 插值优先读进程环境，因此无需改 `.env` 就能注入。
> - 本仓库安全约定不读写 `.env*` 与密钥；`.env` 虽已被 `.gitignore` 忽略，但由 mysql / freeswitch / app 共用，而 app 的模型配置实际以 MySQL `app_config`（页面 / `PUT /api/config`）为准（见上文「重要实现事实」第 1 条），往 `.env` 里填这两个变量对 app 无效，只有 `bailian-bridge` 消费它们。按需内联注入更贴近最小权限。
> - 如果不想每次手敲，可自行把变量写入本地 `.env`（已被忽略），或用 `docker compose --env-file <密钥文件> --profile bailian ...`（该文件须先加入 `.gitignore`）；注意内联值会短暂留在 shell 历史与进程列表中，生产环境建议改用密钥管理服务。

可选环境变量（均有默认值，一般无需改）：

| 变量 | 默认值 | 说明 |
| --- | --- | --- |
| `ASR_MODEL` | `fun-asr-flash-8k-realtime` | 8 kHz 电话客服 ASR；也可换 `paraformer-realtime-8k-v2` |
| `TTS_MODEL` | `cosyvoice-v3-flash` | 流式 TTS 模型 |
| `TTS_VOICE` | `longanyang` | 默认音色；[音色列表](https://docs.bailian.console.aliyun.com/zh/model-studio/cosyvoice-voice-list) 中任选，如 `longxiaochun` |
| `TTS_TOKEN` | 空 | 若设置，Java 握手必须带 `Authorization: Bearer <TTS_TOKEN>`，页面 `tts_token` 同步填同值 |
| `ASR_MAX_SENTENCE_SILENCE` | `600` | VAD 断句静音阈值（ms），默认 1300 对对话偏慢 |
| `DASHSCOPE_WS_URL` | 空 | 手动指定完整 WSS 地址时优先于 `DASHSCOPE_WORKSPACE_ID` |

查看桥接日志确认启动成功：`docker compose logs -f bailian-bridge`（应出现 `Bridge listening on 0.0.0.0:8765`）。

**第 3 步：写入应用配置（页面或 API，热生效）**

```bash
curl -X PUT http://localhost:8080/api/config \
  -H 'Content-Type: application/json' \
  -d '{
    "asr_ws_url": "ws://bailian-bridge:8765/asr",
    "asr_token": "",
    "llm_base_url": "https://dashscope.aliyuncs.com/compatible-mode/v1",
    "llm_api_key": "<你的百炼APIKey>",
    "llm_model": "qwen-plus",
    "tts_ws_url": "ws://bailian-bridge:8765/tts",
    "tts_token": "",
    "tts_voice": "longanyang"
  }'
```

注意：`asr_ws_url` / `tts_ws_url` 是 **app 容器内** 访问的地址，必须用服务名 `bailian-bridge`，不能写 `localhost`；而 `llm_base_url` 是 app 容器出公网访问，写百炼 HTTPS 地址。页面 `http://192.168.31.22:8080`「系统配置 → 模型」填入同样内容亦可。

**第 4 步：验证**

```bash
curl -fsS http://localhost:8080/api/health/doctor
# 期望 modelConfigured: true, aiMode: online
docker compose logs -f bailian-bridge   # 拨测时应看到 ASR start / result / TTS start / frames
docker compose logs -f app              # 查 ASR/LLM/TTS 异常或 FALLBACK
```

手机 Linphone 拨 `1000`：应听到 CosyVoice 播报开场白，说话后字幕与回复逐轮出现，`/api/calls/{id}/turns` 中 `asrMs` / `llmMs` / `ttsMs` 有实际耗时。

**常见坑**：
- `task-failed: Invalid API-Key` → 检查 API Key 与 Workspace ID 是否同属北京地域；
- 握手成功但一直无识别结果 → 检查 `asr_ws_url` 是否为 `/asr`、桥接日志是否有 `ASR start`；
- 只听到预录音 → `tts_ws_url` 未生效或桥接 TTS 失败，系统会回退到离线兜底；
- TTS 长文本被截断 → `WsTtsClient` 单次合成有 10 秒超时，属当前实现约束，语音保持在 10 秒内即可。

---

## 8. 第 5 步：一键验收（可选）

```bash
bash scripts/mvp_acceptance.sh
```

检查 Compose 状态、`/actuator/health`、`/api/health/doctor`、控制台页面、通话列表、配置接口，并打印环回自检命令。

无手机时也可用内置纯 Python SIP/RTP 环回脚本验证媒体链路：

```bash
MSYS_NO_PATHCONV=1 docker run --rm --network container:smart-call-center-freeswitch-1 \
  -v "E:/workspace/smart-call-center/scripts:/scripts:ro" python:3.11-alpine \
  python /scripts/p0_loopback_check.py --host 172.19.0.2 --listen-ip 172.19.0.2
```

输出 `passed: true` 表示 REGISTER → INVITE 200 → RTP PCMU → `mod_audio_fork` → Java 下行 PCM → 上行 RTP 检出全链路正常。

---

## 9. 排障速查表

| 现象 | 优先检查 | 处理 |
| --- | --- | --- |
| Linphone 一直「注册中」/ 注册失败 | ① 手机是否连对 WiFi、能否 ping 通 `192.168.31.22`；② 路由器是否开 AP 隔离；③ 域/代理 IP 是否写错；④ 传输是否为 UDP；⑤ 防火墙 UDP 5060 | 关 AP 隔离；核对域 `192.168.31.22` 与代理 `sip:192.168.31.22:5060;transport=udp`；关闭推送通知与 TLS；Windows 防火墙放行 UDP 5060 |
| 手机在 `10.x` / `172.16-31.x` 网段无法注册 | `freeswitch/conf/autoload_configs/acl.conf.xml` 的 `esl` 列表仅允许 `192.168.0.0/16`、`172.16.0.0/12`、`127.0.0.1/32` | 把手机网段 CIDR 加入 `esl` 白名单，执行 `docker compose up -d --build --force-recreate freeswitch` |
| 能振铃，接听后无声音 / 单通 | ① `EXT_RTP_IP` 是否为手机可达 IP；② UDP 10000–10064 是否放行；③ Linphone 是否开了视频/ICE/SRTP；④ 编解码是否含 PCMU/PCMA | 核对 `sofia status profile internal` 的 `Ext-RTP-IP`；放通 RTP 端口段；关闭视频、ICE、媒体加密；只保留 PCMU/PCMA |
| 接通后立刻断线 | `mod_audio_fork` 未加载或 WS 回连失败 | `docker compose exec freeswitch fs_cli -x "module_exists mod_audio_fork"` 应为 `true`；`/api/health/doctor` 中 `audioProtocol=binary`；查看 `docker compose logs --tail=100 app` |
| 听到的是同一段预录音、内容不随文本变化 | `modelConfigured=false`，`OfflineTtsClient` 对所有文本播同一段 `offline-voice.pcm` | 属当前预录音模式预期行为；如需按文本切换多段预录音或真实语义对话，见第 7 节 |
| 说话没反应 / 打断不灵敏 | RMS VAD 阈值与手机麦克风增益 | 页面「系统配置 → VAD」调低 `VAD_RMS_THRESHOLD`（默认 600）、缩短 `VAD_SPEECH_START_MS`（默认 120）；建议用耳机 |
| 转人工失败或没回切 | `1002` 未注册 | `docker compose exec freeswitch fs_cli -x "show registrations"` 确认 `1002` 在线；未注册时系统应返回 409 并自动回切 AI |
| 手机锁屏后断线/掉注册 | 系统省电策略杀后台、开启推送 | 关闭电池优化、开启 Linphone 后台自启动与保活，关闭推送通知 |
| 换了 WiFi 后全部失效 | 电脑 IP 变化，`ext-sip-ip`/`ext-rtp-ip` 仍是旧 IP | 按第 3 节「IP 变化」更新 `.env` 并重建 freeswitch，手机同步改域与代理 |

**Linphone 日志定位**：设置 → 关于 → 启用调试日志，复现一次注册/呼叫后导出日志，重点看 `REGISTER` 的 `401/200`、`INVITE` 的 `200 OK` 与 SDP 中的 `c=IN IP4 <地址>` 是否指向 `192.168.31.22`。

---

## 10. 常用命令速查

```bash
# 容器与健康
docker compose ps
docker compose logs --tail=100 app
docker compose logs --tail=100 freeswitch
curl -fsS http://localhost:8080/api/health/doctor

# FreeSWITCH 诊断
docker compose exec freeswitch fs_cli -x "status"
docker compose exec freeswitch fs_cli -x "module_exists mod_audio_fork"
docker compose exec freeswitch fs_cli -x "sofia status profile internal reg"
docker compose exec freeswitch fs_cli -x "show channels"
docker compose exec freeswitch fs_cli -x "show registrations"

# 通话与配置查询
curl -fsS "http://localhost:8080/api/calls?page=1&size=5"
curl -fsS http://localhost:8080/api/config
# 注意：POST /api/config/test 当前未实现，连通性以 doctor + 拨测 + app 日志为准
```

---

## 11. 安全与范围提醒

- 演示仅限**可信局域网**（家庭/办公 WiFi）。当前 `internal.xml` 为 `auth-calls=false`、`accept-blind-auth=true`，面向局域网设计，不要直接暴露到公网；`8021`（ESL）、`3306`（MySQL）也不应对公网开放。
- 该 MVP 不接运营商线路，不能拨打真实手机号；SIP Trunk、ACD、录音合规等属于后续演进。
- 不修改 `.env` 中的数据库/ESL 密码并同步到页面配置时，注意保持一致性；密钥不要写入日志或提交到仓库。

---

## 12. 演示前核对清单

- [ ] 手机与电脑连同一 WiFi，可 ping 通电脑 IP，路由器未开 AP 隔离
- [ ] `docker compose ps` 三容器健康，`doctor` 中 `eslConnected=true`、`mysql=OK`
- [ ] FreeSWITCH `ext-sip-ip` / `ext-rtp-ip` = 电脑当前 WLAN IP（当前 `192.168.31.22`）
- [ ] UDP 5060 / 10000–10064 与 TCP 8080 可访问
- [ ] Linphone 以 `1001 / 1001`、域 `192.168.31.22`、UDP 注册成功，`show registrations` 可见
- [ ] Linphone 关闭视频、ICE、媒体加密、推送通知，音频编解码优先 PCMU/PCMA
- [ ] （真实 AI 对话演示）已配置 ASR/LLM/TTS，`modelConfigured=true`
- [ ] （转人工演示）第二设备已注册 `1002 / 1002`
- [ ] 手机浏览器可打开 `http://192.168.31.22:8080` 查看实时字幕与通话记录
