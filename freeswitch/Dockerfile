# syntax=docker/dockerfile:1
# Base image ships FreeSWITCH 1.10 with drachtio's mod_audio_fork and a full
# /usr/local/freeswitch tree. We overlay hoyinli26's fork to obtain binary
# bidirectional PCM, killAudio, stop_play, connect_failed and buffer_overrun.
FROM rajunify123/freeswitch-mod-audio-fork:v1 AS builder

USER root
# Debian bullseye security archives are frozen; enable the snapshot pinned in
# the base image so apt resolves consistent package versions.
RUN sed -i '/^deb http:\/\/deb.debian.org/d; s/^# deb http:\/\/snapshot.debian.org/deb http:\/\/snapshot.debian.org/' /etc/apt/sources.list \
    && apt-get -o Acquire::Check-Valid-Until=false update \
    && apt-get install -y --no-install-recommends \
        cmake pkg-config build-essential libwebsockets-dev libspeex-dev libspeexdsp-dev \
        libboost-all-dev git ca-certificates \
    && rm -rf /var/lib/apt/lists/* \
    # Remove base image's libwebsockets 3.2.3 headers/libs/pkgconfig so the
    # 4.0.20 headers and runtime ABI match (otherwise lws_create_context fails).
    && rm -f /usr/local/lib/pkgconfig/libwebsockets.pc /usr/local/lib/libwebsockets.so* \
             /usr/local/lib/libwebsockets.a /usr/local/include/libwebsockets.h \
    && rm -rf /usr/local/include/libwebsockets \
    && ldconfig

ENV PKG_CONFIG_PATH=/usr/lib/x86_64-linux-gnu/pkgconfig

WORKDIR /usr/src/mod_audio_fork
# Debian 11 ships libwebsockets 4.0: drop the 4.3-only retry policy fields.
RUN git clone --depth 1 https://github.com/hoyinli26/mod_audio_fork.git . \
    && sed -i '/static const lws_retry_bo_t retry = {/,/^};/d; /info.retry_and_idle_policy = &retry;/d' audio_pipe.cpp

ENV FREESWITCH_INCLUDE_DIR=/usr/local/freeswitch/include/freeswitch \
    FREESWITCH_LIBRARY=/usr/local/freeswitch/lib/libfreeswitch.so \
    FREESWITCH_MOD_DIR=/usr/local/freeswitch/lib/freeswitch/mod
RUN chmod +x build.sh && ./build.sh build && ./build.sh install

FROM rajunify123/freeswitch-mod-audio-fork:v1

USER root
COPY --from=builder /usr/local/freeswitch/lib/freeswitch/mod/mod_audio_fork.so /usr/local/freeswitch/lib/freeswitch/mod/mod_audio_fork.so
# The builder's libwebsockets ABI is newer than the base image's libwebsockets.so.15.
COPY --from=builder /usr/lib/x86_64-linux-gnu/libwebsockets.so.16* /usr/local/lib/
COPY --from=builder /usr/lib/x86_64-linux-gnu/libev.so.4* /usr/lib/x86_64-linux-gnu/libuv.so.1* /usr/local/lib/
COPY --from=builder /lib/x86_64-linux-gnu/libcap.so.2* /usr/local/lib/
RUN echo '/usr/local/freeswitch/lib' > /etc/ld.so.conf.d/freeswitch.conf && ldconfig
COPY conf/entrypoint.sh /usr/local/freeswitch/entrypoint.sh
COPY conf/vars.xml /usr/local/freeswitch/conf/vars.xml
COPY conf/dialplan/default.xml /usr/local/freeswitch/conf/dialplan/default.xml
COPY conf/sip_profiles/internal.xml /usr/local/freeswitch/conf/sip_profiles/internal.xml
COPY conf/autoload_configs/event_socket.conf.xml /usr/local/freeswitch/conf/autoload_configs/event_socket.conf.xml
COPY conf/autoload_configs/acl.conf.xml /usr/local/freeswitch/conf/autoload_configs/acl.conf.xml
COPY conf/directory/default/1000.xml /usr/local/freeswitch/conf/directory/default/1000.xml
COPY conf/directory/default/1001.xml /usr/local/freeswitch/conf/directory/default/1001.xml
COPY conf/directory/default/1002.xml /usr/local/freeswitch/conf/directory/default/1002.xml
# Docker Desktop bridge gives no routable IPv6, and the stock external profile
# references unset ${external_rtp_ip}/${external_sip_ip} which makes mod_sofia
# fail at startup. MVP uses the IPv4 internal profile only.
RUN rm -f /usr/local/freeswitch/conf/sip_profiles/external*.xml \
          /usr/local/freeswitch/conf/sip_profiles/internal-ipv6.xml \
    && rm -rf /usr/local/freeswitch/conf/sip_profiles/external \
              /usr/local/freeswitch/conf/sip_profiles/external-ipv6 \
    && chmod +x /usr/local/freeswitch/entrypoint.sh

# Debian 11 ships libwebsockets 4.0 where ka_time requires a matching
# ka_interval; disabling TCP keepalive avoids the ABI mismatch on context init.
ENV MOD_AUDIO_FORK_TCP_KEEPALIVE_SECS=0

EXPOSE 5060/udp 5060/tcp 5080/udp 5080/tcp 8021/tcp 10000-10064/udp
ENTRYPOINT ["/usr/local/freeswitch/entrypoint.sh"]
