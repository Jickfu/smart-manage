-- 业务响应一直包含分类名称，仅补齐对外交付的版本元数据，不改变 API 载荷与路径。
UPDATE t_sys_openapi_release
SET response_schema = jsonb_set(response_schema, '{properties,categoryName}', '{"type":"string"}'::jsonb, true),
    response_example = jsonb_set(response_example, '{categoryName}', '"分类名称"'::jsonb, true),
    version = version + 1,
    update_time = now()
WHERE operation_key = 'sys.basicData.items.queryByCategory'
  AND api_number = 'sys.basic-data.items'
  AND api_version = 'v1'
  AND system_preset = true;
