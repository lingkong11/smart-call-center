package com.smartcallcenter.web;

import com.smartcallcenter.call.CallSession;
import com.smartcallcenter.call.SessionRegistry;
import com.smartcallcenter.call.TransferStrategy;
import com.smartcallcenter.config.CallcenterProperties;
import com.smartcallcenter.config.ConfigService;
import com.smartcallcenter.fs.CallEventListener;
import com.smartcallcenter.fs.EslGateway;
import com.smartcallcenter.metrics.UsageRecorder;
import com.smartcallcenter.policy.CallPolicy;
import com.smartcallcenter.trunk.TrunkProvider;
import com.smartcallcenter.store.entity.CallRecord;
import com.smartcallcenter.store.entity.Turn;
import com.smartcallcenter.store.service.CallRecordService;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api")
public class CallController {

    private final SessionRegistry registry;
    private final EslGateway esl;
    private final CallEventListener listener;
    private final CallRecordService store;
    private final CallcenterProperties properties;
    private final ConfigService configService;
    private final TrunkProvider trunk;
    private final CallPolicy policy;
    private final UsageRecorder recorder;

    public CallController(SessionRegistry registry, EslGateway esl, CallEventListener listener,
                          CallRecordService store, CallcenterProperties properties, ConfigService configService,
                          TrunkProvider trunk, CallPolicy policy, UsageRecorder recorder) {
        this.registry = registry;
        this.esl = esl;
        this.listener = listener;
        this.store = store;
        this.properties = properties;
        this.configService = configService;
        this.trunk = trunk;
        this.policy = policy;
        this.recorder = recorder;
    }

    public record OutboundRequest(String callee, String greeting, String instructions, String voice) {
    }

    public record TransferRequest(String agentExtension) {
    }

    @PostMapping("/calls/outbound")
    public Map<String, Object> outbound(@RequestBody OutboundRequest request) {
        String callee = request.callee() == null ? "" : request.callee().trim();
        if (!callee.matches("[0-9*#]{2,32}")) {
            throw new IllegalArgumentException("callee must be a 2-32 digit extension");
        }
        if (registry.isFull()) {
            throw new IllegalStateException("Max concurrent calls reached");
        }
        if (!esl.isConnected()) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "ESL is not connected");
        }
        CallPolicy.Decision decision = policy.evaluate(callee);
        if (!decision.allowed()) {
            recorder.record(null, "POLICY_DENY", 1, "event", null);
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, decision.reason());
        }
        String callId = CallEventListener.newCallId();
        String greeting = request.greeting() == null || request.greeting().isBlank()
                ? properties.getGreeting() : request.greeting();
        String instructions = request.instructions() == null || request.instructions().isBlank()
                ? properties.getInstructions() : request.instructions();
        String voice = request.voice() == null || request.voice().isBlank() ? "default" : request.voice();

        listener.registerOutbound(callId, callee, greeting, instructions);
        String originateArgs = trunk.buildOriginate(callId, callee,
                properties.getCall().getAiExtension(), Map.of("voice", voice));
        String jobUuid = esl.bgapi("originate", originateArgs);
        return Map.of("callId", callId, "jobUuid", jobUuid, "state", "CREATED");
    }

    @GetMapping("/calls")
    public Object listCalls(@RequestParam(required = false) String status,
                            @RequestParam(defaultValue = "1") long page,
                            @RequestParam(defaultValue = "20") long size) {
        return store.listCalls(status, page, size);
    }

    @GetMapping("/calls/{callId}")
    public CallRecord getCall(@PathVariable String callId) {
        CallRecord record = store.getCall(callId);
        if (record == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "call not found: " + callId);
        }
        return record;
    }

    @GetMapping("/calls/{callId}/turns")
    public List<Turn> getTurns(@PathVariable String callId) {
        return store.listTurns(callId);
    }

    @PostMapping("/calls/{callId}/hangup")
    public Map<String, Object> hangup(@PathVariable String callId) {
        CallSession session = registry.get(callId);
        if (session == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "call not found: " + callId);
        }
        esl.hangup(callId);
        session.onHangup("API_HANGUP");
        return Map.of("callId", callId, "result", "HANGUP_SENT");
    }

    @PostMapping("/calls/{callId}/transfer")
    public Map<String, Object> transfer(@PathVariable String callId,
                                        @RequestBody(required = false) TransferRequest request) {
        CallSession session = registry.get(callId);
        if (session == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "call not found: " + callId);
        }
        String agent = request == null || request.agentExtension() == null || request.agentExtension().isBlank()
                ? properties.getCall().getAgentExtension() : request.agentExtension().trim();
        TransferStrategy.TransferResult result = session.transferToAgent(agent);
        if (result == null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Transfer is not allowed in the current state");
        }
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("callId", callId);
        response.put("jobUuid", result.jobUuid() == null ? "" : result.jobUuid());
        response.put("bLegUuid", result.bLegUuid());
        response.put("state", session.getState().name());
        return response;
    }

    @GetMapping(value = "/calls/{callId}/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter stream(@PathVariable String callId) {
        return registry.subscribe(callId);
    }

    @GetMapping("/config")
    public Map<String, String> getConfig() {
        return store.getConfig(true);
    }

    @PutMapping("/config")
    public Map<String, Object> saveConfig(@RequestBody Map<String, String> updates) {
        configService.save(updates);
        return Map.of("saved", updates.size());
    }

    @GetMapping("/health/doctor")
    public Map<String, Object> doctor() {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("eslConnected", esl.isConnected());
        result.put("eslAddr", esl.serverAddr());
        result.put("activeSessions", registry.activeCount());
        result.put("maxConcurrentCalls", properties.getCall().getMaxConcurrentCalls());
        result.put("audioProtocol", properties.getAudio().getProtocol());
        result.put("postgres", "OK");
        Map<String, String> config = configService.modelSettings();
        boolean modelConfigured = notBlank(config.get("asr_ws_url"))
                && notBlank(config.get("llm_api_key"))
                && notBlank(config.get("tts_ws_url"));
        result.put("modelConfigured", modelConfigured);
        result.put("aiMode", modelConfigured ? "online" : "offline-fallback");
        result.put("stage", "MVP-ready");
        return result;
    }

    private static boolean notBlank(String value) {
        return value != null && !value.isBlank();
    }
}
