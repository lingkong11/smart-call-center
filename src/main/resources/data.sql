INSERT IGNORE INTO app_config (config_key, config_value, is_secret, category) VALUES
  ('greeting', '您好，我是智能语音助手，请问有什么可以帮您？', 0, 'prompt'),
  ('instructions', '你是简洁专业的电话客服助手。', 0, 'prompt'),
  ('fallback_text', '抱歉，系统暂时繁忙，请稍后再试。', 0, 'prompt'),
  ('ai_extension', '1000', 0, 'call'),
  ('agent_extension', '1002', 0, 'call'),
  ('transfer_digit', '9', 0, 'call'),
  ('vad_rms_threshold', '600', 0, 'vad'),
  ('vad_speech_start_ms', '120', 0, 'vad'),
  ('vad_tail_silence_ms', '600', 0, 'vad'),
  ('vad_barge_in_enabled', 'true', 0, 'vad'),
  ('asr_ws_url', '', 0, 'model'),
  ('asr_token', '', 1, 'model'),
  ('llm_base_url', '', 0, 'model'),
  ('llm_api_key', '', 1, 'model'),
  ('llm_model', 'qwen-plus', 0, 'model'),
  ('tts_ws_url', '', 0, 'model'),
  ('tts_token', '', 1, 'model'),
  ('tts_voice', '', 0, 'model');

INSERT IGNORE INTO orders (order_no, customer_phone, status, amount, product, eta) VALUES
  ('20260001', '1001', '已发货', 299.00, '智能降噪耳机', '预计明日送达'),
  ('20260002', '1001', '待付款', 129.00, '无线充电底座', '付款后 24 小时内发货'),
  ('20260003', '1002', '派送中', 599.00, '蓝牙音箱', '预计今日 18:00 前送达'),
  ('20260004', '1002', '已完成', 89.00, '手机支架', '已签收');
