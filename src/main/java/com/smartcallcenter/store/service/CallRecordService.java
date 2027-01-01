package com.smartcallcenter.store.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.smartcallcenter.store.entity.AppConfig;
import com.smartcallcenter.store.entity.CallRecord;
import com.smartcallcenter.store.entity.Turn;
import com.smartcallcenter.store.mapper.AppConfigMapper;
import com.smartcallcenter.store.mapper.CallMapper;
import com.smartcallcenter.store.mapper.TurnMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.Map;

@Service
public class CallRecordService {

    private final CallMapper callMapper;
    private final TurnMapper turnMapper;
    private final AppConfigMapper appConfigMapper;

    public CallRecordService(CallMapper callMapper, TurnMapper turnMapper, AppConfigMapper appConfigMapper) {
        this.callMapper = callMapper;
        this.turnMapper = turnMapper;
        this.appConfigMapper = appConfigMapper;
    }

    public void createCall(CallRecord call) {
        callMapper.insert(call);
    }

    public void updateCall(CallRecord call) {
        callMapper.updateById(call);
    }

    public CallRecord getCall(String callId) {
        return callMapper.selectById(callId);
    }

    public IPage<CallRecord> listCalls(String status, long page, long size) {
        Page<CallRecord> p = new Page<>(Math.max(1, page), Math.min(100, Math.max(1, size)));
        LambdaQueryWrapper<CallRecord> query = new LambdaQueryWrapper<CallRecord>()
                .eq(status != null && !status.isBlank(), CallRecord::getStatus, status)
                .orderByDesc(CallRecord::getStartedAt);
        return callMapper.selectPage(p, query);
    }

    public void appendTurn(Turn turn) {
        turnMapper.insert(turn);
    }

    public java.util.List<Turn> listTurns(String callId) {
        return turnMapper.selectList(new LambdaQueryWrapper<Turn>()
                .eq(Turn::getCallId, callId)
                .orderByAsc(Turn::getSeq));
    }

    public Map<String, String> getConfig(boolean maskSecrets) {
        Map<String, String> result = new LinkedHashMap<>();
        for (AppConfig item : appConfigMapper.selectList(null)) {
            boolean secret = Boolean.TRUE.equals(item.getIsSecret());
            String value = item.getConfigValue() == null ? "" : item.getConfigValue();
            result.put(item.getConfigKey(), maskSecrets && secret && !value.isEmpty() ? "****" : value);
        }
        return result;
    }

    @Transactional
    public void saveConfig(Map<String, String> updates) {
        for (Map.Entry<String, String> entry : updates.entrySet()) {
            String key = entry.getKey();
            String value = entry.getValue();
            AppConfig existing = appConfigMapper.selectOne(
                    new LambdaQueryWrapper<AppConfig>().eq(AppConfig::getConfigKey, key));
            boolean secret = existing != null && Boolean.TRUE.equals(existing.getIsSecret());
            if ("****".equals(value) || (secret && (value == null || value.isEmpty()))) {
                continue; // masked or blank: keep the stored value
            }
            if (existing == null) {
                AppConfig config = new AppConfig();
                config.setConfigKey(key);
                config.setConfigValue(value == null ? "" : value);
                config.setIsSecret("llm_api_key".equals(key) || "asr_token".equals(key)
                        || "tts_token".equals(key));
                config.setCategory("general");
                appConfigMapper.insert(config);
            } else {
                existing.setConfigValue(value == null ? "" : value);
                appConfigMapper.update(existing,
                        new LambdaQueryWrapper<AppConfig>().eq(AppConfig::getConfigKey, key));
            }
        }
    }
}
