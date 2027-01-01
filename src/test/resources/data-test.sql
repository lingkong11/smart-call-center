MERGE INTO tenant (id, code, name, mode) KEY(id) VALUES (1, 'default', '默认租户', 'private');

MERGE INTO app_config (config_key, tenant_id, config_value, is_secret, category) KEY(tenant_id, config_key) VALUES
  ('greeting', 1, '您好，我是智能语音助手，请问有什么可以帮您？', FALSE, 'prompt'),
  ('instructions', 1, '你是简洁专业的电话客服助手。', FALSE, 'prompt'),
  ('fallback_text', 1, '抱歉，系统暂时繁忙，请稍后再试。', FALSE, 'prompt'),
  ('ai_extension', 1, '1000', FALSE, 'call'),
  ('agent_extension', 1, '1002', FALSE, 'call'),
  ('transfer_digit', 1, '9', FALSE, 'call'),
  ('vad_rms_threshold', 1, '600', FALSE, 'vad'),
  ('vad_speech_start_ms', 1, '120', FALSE, 'vad'),
  ('vad_tail_silence_ms', 1, '600', FALSE, 'vad'),
  ('vad_barge_in_enabled', 1, 'true', FALSE, 'vad'),
  ('asr_ws_url', 1, '', FALSE, 'model'),
  ('asr_token', 1, '', TRUE, 'model'),
  ('llm_base_url', 1, '', FALSE, 'model'),
  ('llm_api_key', 1, '', TRUE, 'model'),
  ('llm_model', 1, 'qwen-plus', FALSE, 'model'),
  ('tts_ws_url', 1, '', FALSE, 'model'),
  ('tts_token', 1, '', TRUE, 'model'),
  ('tts_voice', 1, '', FALSE, 'model');

MERGE INTO orders (order_no, tenant_id, customer_phone, status, amount, product, eta) KEY(order_no) VALUES
  ('20260001', 1, '1001', '已发货', 299.00, '智能降噪耳机', '预计明日送达'),
  ('20260002', 1, '1001', '待付款', 129.00, '无线充电底座', '付款后 24 小时内发货'),
  ('20260003', 1, '1002', '派送中', 599.00, '蓝牙音箱', '预计今日 18:00 前送达'),
  ('20260004', 1, '1002', '已完成', 89.00, '手机支架', '已签收');
