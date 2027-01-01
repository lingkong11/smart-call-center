package com.smartcallcenter.fs;

import com.smartcallcenter.config.CallcenterProperties;
import link.thingscloud.freeswitch.esl.InboundClient;
import link.thingscloud.freeswitch.esl.ServerConnectionListener;
import link.thingscloud.freeswitch.esl.inbound.option.InboundClientOption;
import link.thingscloud.freeswitch.esl.inbound.option.ServerOption;
import link.thingscloud.freeswitch.esl.transport.CommandResponse;
import link.thingscloud.freeswitch.esl.transport.message.EslHeaders;
import link.thingscloud.freeswitch.esl.transport.message.EslMessage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Inbound ESL client wrapper. Owns the single TCP 8021 connection to FreeSWITCH
 * and exposes typed command helpers used by the call state machine.
 */
@Component
public class EslGateway implements ServerConnectionListener, SmartLifecycle {

    private static final Logger log = LoggerFactory.getLogger(EslGateway.class);

    private final CallcenterProperties properties;
    private final CallEventListener eventListener;
    private final ScheduledExecutorService subscriptionRetry = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "esl-subscription-retry");
        t.setDaemon(true);
        return t;
    });
    private final AtomicBoolean running = new AtomicBoolean(false);
    private volatile InboundClient client;
    private volatile String serverAddr;
    private volatile boolean connected;

    public EslGateway(CallcenterProperties properties, CallEventListener eventListener) {
        this.properties = properties;
        this.eventListener = eventListener;
    }

    @Override
    public void start() {
        if (!properties.getEsl().isEnabled() || !running.compareAndSet(false, true)) {
            return;
        }
        connect();
    }

    @Override
    public void stop() {
        running.set(false);
        connected = false;
        InboundClient current = client;
        client = null;
        if (current != null) {
            try {
                current.shutdown();
            } catch (Exception e) {
                log.warn("ESL shutdown failed", e);
            }
        }
        subscriptionRetry.shutdownNow();
    }

    @Override
    public boolean isRunning() {
        return running.get();
    }

    public boolean isConnected() {
        return connected && client != null;
    }

    public String serverAddr() {
        return serverAddr;
    }

    private void connect() {
        CallcenterProperties.Esl esl = properties.getEsl();
        // The ESL client authenticates by matching the Netty remote address (IP:port)
        // against ServerOption.addr(), so resolve the service hostname to an IP first.
        String host = esl.getHost();
        try {
            host = InetAddress.getByName(host).getHostAddress();
        } catch (UnknownHostException e) {
            log.warn("Could not resolve ESL host {}, using literal", host, e);
        }
        ServerOption server = new ServerOption(host, esl.getPort()).password(esl.getPassword());
        InboundClientOption option = new InboundClientOption()
                .defaultPassword(esl.getPassword())
                .serverConnectionListener(this)
                .addListener(eventListener)
                .addEvents(esl.getEventSubscriptions().toArray(new String[0]))
                .addServerOption(server);
        client = InboundClient.newInstance(option);
        client.start();
        log.info("ESL inbound client started for {}", server.addr());
    }

    @Override
    public void onOpened(ServerOption serverOption) {
        serverAddr = serverOption.addr();
        connected = true;
        log.info("ESL connected: {}", serverAddr);
        scheduleEventSubscription(0);
    }

    /** The Netty command channel is not always ready inside onOpened; retry until subscribed. */
    private void scheduleEventSubscription(int attempt) {
        subscriptionRetry.schedule(() -> {
            if (!connected) {
                return;
            }
            try {
                String events = String.join(" ", properties.getEsl().getEventSubscriptions());
                InboundClient current = client;
                if (current == null) {
                    return;
                }
                CommandResponse response = current.setEventSubscriptions(serverAddr, "plain", events);
                if (!response.isOk()) {
                    throw new IllegalStateException(response.getReplyText());
                }
                log.info("ESL event subscriptions applied: {}", events);
            } catch (Exception e) {
                if (attempt < 5) {
                    log.warn("ESL subscription attempt {} failed: {}", attempt + 1, e.getMessage());
                    scheduleEventSubscription(attempt + 1);
                } else {
                    log.warn("Failed to apply ESL event subscriptions: {}", e.getMessage());
                }
            }
        }, attempt == 0 ? 200 : 500, TimeUnit.MILLISECONDS);
    }

    @Override
    public void onClosed(ServerOption serverOption) {
        connected = false;
        log.warn("ESL disconnected: {}", serverOption.addr());
    }

    /** Runs a synchronous ESL API command and returns the reply text. */
    public String api(String command, String arg) {
        InboundClient current = requireClient();
        EslMessage response = current.sendSyncApiCommand(serverAddr, command, arg,
                properties.getEsl().getCommandTimeoutSeconds());
        // Inbound ESL "api" commands return Content-Type: api/response with the
        // +OK/-ERR line in the body; "command/reply" puts it in Reply-Text.
        String reply = response.getHeaderValue(EslHeaders.Name.REPLY_TEXT);
        if (reply == null && response.getBodyLines() != null && !response.getBodyLines().isEmpty()) {
            reply = response.getBodyLines().get(0);
        }
        if (reply == null || !reply.startsWith("+OK")) {
            throw new IllegalStateException("ESL command failed: " + command + " " + arg + " -> " + reply);
        }
        return reply;
    }

    /** Runs a non-blocking bgapi command (used for originate, which waits for answer). */
    public String bgapi(String command, String arg) {
        return requireClient().sendAsyncApiCommand(serverAddr, command, arg);
    }

    private InboundClient requireClient() {
        InboundClient current = client;
        if (!connected || current == null) {
            throw new IllegalStateException("ESL is not connected");
        }
        return current;
    }

    public String audioForkStart(String uuid, String wsUrl, String callId, boolean binary, int sampleRate) {
        return api("uuid_audio_fork", EslCommand.audioForkStart(uuid, wsUrl, callId, binary, sampleRate));
    }

    public String audioForkStop(String uuid) {
        return api("uuid_audio_fork", EslCommand.audioForkStop(uuid));
    }

    public String audioForkStopPlay(String uuid) {
        return api("uuid_audio_fork", EslCommand.audioForkStopPlay(uuid));
    }

    public String hangup(String uuid) {
        return api("uuid_kill", EslCommand.hangup(uuid));
    }

    public String originate(String callId, String callee, String aiExtension, Map<String, String> variables) {
        return bgapi("originate", EslCommand.originate(callId, callee, aiExtension, variables));
    }

    public String originateAgent(String agentExtension, String bLegUuid, String aLegUuid,
                                 Map<String, String> variables) {
        return bgapi("originate", EslCommand.originateAgent(agentExtension, bLegUuid, aLegUuid, variables));
    }

    public String bridge(String aLegUuid, String bLegUuid) {
        return api("uuid_bridge", EslCommand.bridge(aLegUuid, bLegUuid));
    }

    /** Checks whether a local SIP extension is currently registered on FreeSWITCH. */
    public boolean isExtensionRegistered(String extension) {
        try {
            EslMessage response = requireClient().sendSyncApiCommand(serverAddr, "show",
                    "registrations", properties.getEsl().getCommandTimeoutSeconds());
            if (response.getBodyLines() == null) {
                return false;
            }
            for (String line : response.getBodyLines()) {
                if (line == null || line.startsWith("reg_user,") || line.isBlank()) {
                    continue;
                }
                int comma = line.indexOf(',');
                String user = comma > 0 ? line.substring(0, comma) : line.trim();
                if (extension.equals(user)) {
                    return true;
                }
            }
            return false;
        } catch (Exception e) {
            log.debug("Registration lookup failed for {}, letting originate decide: {}", extension, e.getMessage());
            return true;
        }
    }
}
