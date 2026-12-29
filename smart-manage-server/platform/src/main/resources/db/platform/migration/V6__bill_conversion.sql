-- 草稿和发布快照属于平台配置，业务对象由各自模块管理。可选领域卸载后保留可审阅的规则。
CREATE TABLE public.t_sys_bill_conversion (
    id bigint PRIMARY KEY,
    number varchar(64) NOT NULL UNIQUE,
    name varchar(100) NOT NULL,
    source_key varchar(120) NOT NULL,
    target_key varchar(120) NOT NULL,
    source_version integer NOT NULL CHECK (source_version > 0),
    target_version integer NOT NULL CHECK (target_version > 0),
    draft text NOT NULL,
    published_version integer NOT NULL DEFAULT 0 CHECK (published_version >= 0),
    changed boolean NOT NULL DEFAULT true,
    version integer NOT NULL DEFAULT 0,
    create_time timestamp NOT NULL DEFAULT now(),
    update_time timestamp NOT NULL DEFAULT now(),
    create_user bigint NOT NULL,
    update_user bigint NOT NULL
);
CREATE INDEX idx_sys_bill_conversion_route ON public.t_sys_bill_conversion (source_key, target_key);
CREATE TABLE public.t_sys_bill_conversion_release (
    id bigint PRIMARY KEY,
    rule_id bigint NOT NULL REFERENCES public.t_sys_bill_conversion(id),
    published_version integer NOT NULL CHECK (published_version > 0),
    name varchar(100) NOT NULL,
    definition text NOT NULL,
    create_time timestamp NOT NULL DEFAULT now(),
    create_user bigint NOT NULL,
    UNIQUE (rule_id, published_version)
);
COMMENT ON TABLE public.t_sys_bill_conversion IS '单据转换规则';
COMMENT ON COLUMN public.t_sys_bill_conversion.id IS 'ID';
COMMENT ON COLUMN public.t_sys_bill_conversion.number IS '规则编码';
COMMENT ON COLUMN public.t_sys_bill_conversion.name IS '规则名称';
COMMENT ON COLUMN public.t_sys_bill_conversion.source_key IS '源对象业务键';
COMMENT ON COLUMN public.t_sys_bill_conversion.target_key IS '目标对象业务键';
COMMENT ON COLUMN public.t_sys_bill_conversion.source_version IS '源对象定义版本';
COMMENT ON COLUMN public.t_sys_bill_conversion.target_version IS '目标对象定义版本';
COMMENT ON COLUMN public.t_sys_bill_conversion.draft IS '草稿及所绑定的对象结构';
COMMENT ON COLUMN public.t_sys_bill_conversion.published_version IS '最新发布版本，零为未发布';
COMMENT ON COLUMN public.t_sys_bill_conversion.changed IS '是否有未发布的修改';
COMMENT ON COLUMN public.t_sys_bill_conversion.version IS '版本号';
COMMENT ON COLUMN public.t_sys_bill_conversion.create_time IS '创建时间';
COMMENT ON COLUMN public.t_sys_bill_conversion.update_time IS '更新时间';
COMMENT ON COLUMN public.t_sys_bill_conversion.create_user IS '创建人';
COMMENT ON COLUMN public.t_sys_bill_conversion.update_user IS '修改人';
COMMENT ON TABLE public.t_sys_bill_conversion_release IS '单据转换发布快照';
COMMENT ON COLUMN public.t_sys_bill_conversion_release.id IS 'ID';
COMMENT ON COLUMN public.t_sys_bill_conversion_release.rule_id IS '转换规则ID';
COMMENT ON COLUMN public.t_sys_bill_conversion_release.published_version IS '发布版本';
COMMENT ON COLUMN public.t_sys_bill_conversion_release.name IS '发布时规则名称';
COMMENT ON COLUMN public.t_sys_bill_conversion_release.definition IS '已发布规则及依赖结构快照';
COMMENT ON COLUMN public.t_sys_bill_conversion_release.create_time IS '发布时间';
COMMENT ON COLUMN public.t_sys_bill_conversion_release.create_user IS '发布人';

INSERT INTO public.t_sys_feature (id, feature_key, app_id, default_name, default_seq, description)
VALUES (570000000000001200, 'sys/development/bill-conversion', 570000000000001000, '单据转换', 30, '配置、试算与发布单据转换规则');

INSERT INTO public.t_sys_permission (id, name, number, feature_id, administrator_only)
VALUES (570000000000001201, '单据转换-列表', 'sys:development:bill-conversion:listPage', 570000000000001200, true),
       (570000000000001202, '单据转换-详情', 'sys:development:bill-conversion:detail', 570000000000001200, true),
       (570000000000001203, '单据转换-保存', 'sys:development:bill-conversion:save', 570000000000001200, true),
       (570000000000001204, '单据转换-发布', 'sys:development:bill-conversion:publish', 570000000000001200, true),
       (570000000000001205, '单据转换-校验', 'sys:development:bill-conversion:validate', 570000000000001200, true),
       (570000000000001206, '单据转换-试算', 'sys:development:bill-conversion:simulate', 570000000000001200, true),
       (570000000000001207, '单据转换-选择源单', 'sys:development:bill-conversion:sourcePage', 570000000000001200, true),
       (570000000000001208, '单据转换-插件目录', 'sys:development:bill-conversion:catalog', 570000000000001200, true),
       (570000000000001209, '单据转换-选择固定值', 'sys:development:bill-conversion:constantPage', 570000000000001200, true);

INSERT INTO public.t_sys_menu (id, number, name, level, parent_id, app_id, permission_id, path, component, icon, sort, feature_id, target_type)
VALUES (570000000000001210, 'bill_conversion', '单据转换', 1, 0, 570000000000001000, 570000000000001201,
        '/sys/development/bill-conversion', 'sys/development/bill-conversion', 'SwapOutlined', 70, 570000000000001200, 'INTERNAL_PAGE');
