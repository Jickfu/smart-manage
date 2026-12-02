-- 在线和历史父表同步扩展，保留整月 DETACH/ATTACH 归档兼容性；旧日志不回填正文。
ALTER TABLE t_sys_openapi_invocation_log
    ADD COLUMN request_body text,
    ADD COLUMN response_body text,
    ADD COLUMN request_body_truncated boolean NOT NULL DEFAULT false,
    ADD COLUMN response_body_truncated boolean NOT NULL DEFAULT false,
    ADD CONSTRAINT ck_sys_openapi_invocation_request_body_length CHECK (request_body IS NULL OR octet_length(request_body) <= 16384),
    ADD CONSTRAINT ck_sys_openapi_invocation_response_body_length CHECK (response_body IS NULL OR octet_length(response_body) <= 16384);

ALTER TABLE t_sys_openapi_invocation_log_history
    ADD COLUMN request_body text,
    ADD COLUMN response_body text,
    ADD COLUMN request_body_truncated boolean NOT NULL DEFAULT false,
    ADD COLUMN response_body_truncated boolean NOT NULL DEFAULT false,
    ADD CONSTRAINT ck_sys_openapi_invocation_request_body_length CHECK (request_body IS NULL OR octet_length(request_body) <= 16384),
    ADD CONSTRAINT ck_sys_openapi_invocation_response_body_length CHECK (response_body IS NULL OR octet_length(response_body) <= 16384);

COMMENT ON TABLE t_sys_openapi_invocation_log IS 'OpenAPI 调用审计，正文仅保存递归脱敏后各不超过16 KiB的业务副本，不保存凭据';
COMMENT ON COLUMN t_sys_openapi_invocation_log.request_body IS '脱敏请求正文，历史记录或未安全采集时为空';
COMMENT ON COLUMN t_sys_openapi_invocation_log.response_body IS '加密前完整业务响应的脱敏副本，历史记录或未安全采集时为空';
COMMENT ON COLUMN t_sys_openapi_invocation_log.request_body_truncated IS '脱敏请求正文是否超过16 KiB并已截断';
COMMENT ON COLUMN t_sys_openapi_invocation_log.response_body_truncated IS '脱敏响应正文是否超过16 KiB并已截断';

COMMENT ON TABLE t_sys_openapi_invocation_log_history IS 'OpenAPI 历史调用审计（月度分区父表），正文仅保留脱敏业务副本';
COMMENT ON COLUMN t_sys_openapi_invocation_log_history.request_body IS '脱敏请求正文，历史记录或未安全采集时为空';
COMMENT ON COLUMN t_sys_openapi_invocation_log_history.response_body IS '加密前完整业务响应的脱敏副本，历史记录或未安全采集时为空';
COMMENT ON COLUMN t_sys_openapi_invocation_log_history.request_body_truncated IS '脱敏请求正文是否超过16 KiB并已截断';
COMMENT ON COLUMN t_sys_openapi_invocation_log_history.response_body_truncated IS '脱敏响应正文是否超过16 KiB并已截断';
