#!/usr/bin/env bash
set -euo pipefail

CONF_DIR=/usr/local/freeswitch/conf
EXT_SIP_IP="${EXT_SIP_IP:-$(hostname -i | awk '{print $1}')}"
EXT_RTP_IP="${EXT_RTP_IP:-$EXT_SIP_IP}"
ESL_PASSWORD="${ESL_PASSWORD:-ClueCon}"

# Render runtime parameters into our custom configuration files.
for file in \
  "$CONF_DIR/vars.xml" \
  "$CONF_DIR/sip_profiles/internal.xml" \
  "$CONF_DIR/autoload_configs/event_socket.conf.xml"; do
  sed -i \
    -e "s|__EXT_SIP_IP__|${EXT_SIP_IP}|g" \
    -e "s|__EXT_RTP_IP__|${EXT_RTP_IP}|g" \
    -e "s|__ESL_PASSWORD__|${ESL_PASSWORD}|g" \
    "$file"
done

# Keep the RTP port range small enough for Docker Desktop port publishing.
SWITCH_CONF="$CONF_DIR/autoload_configs/switch.conf.xml"
set_rtp_port() {
  local name="$1" value="$2" file="$3"
  # Drop the commented-out stock example before inserting the active value.
  sed -i -E "/<!--.*name=\"$name\".*-->/d" "$file"
  if grep -q "name=\"$name\"" "$file"; then
    sed -i -E "s|(<param name=\"$name\" value=\")[^\"]*(\")|\\1$value\\2|" "$file"
  else
    sed -i "s|</settings>|  <param name=\"$name\" value=\"$value\"/>\n  </settings>|" "$file"
  fi
}
set_rtp_port rtp-start-port 10000 "$SWITCH_CONF"
set_rtp_port rtp-end-port 10064 "$SWITCH_CONF"

# Ensure mod_audio_fork is loaded by the base image's module manifest.
MODULES="$CONF_DIR/autoload_configs/modules.conf.xml"
if ! grep -q 'mod_audio_fork' "$MODULES"; then
  sed -i 's|</modules>|<load module="mod_audio_fork"/>\n  </modules>|' "$MODULES"
fi

exec /usr/local/freeswitch/bin/freeswitch \
  -nonat -nf -c \
  -conf /usr/local/freeswitch/conf \
  -log /usr/local/freeswitch/log \
  -db /usr/local/freeswitch/db \
  -run /usr/local/freeswitch/run
