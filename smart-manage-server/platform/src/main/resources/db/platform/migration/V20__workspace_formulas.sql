-- 公式目录只保存参数和声明式表达式。已发布版本不可覆盖，宿主以冻结的版本快照在其他环境运行。
CREATE TABLE public.t_sys_workspace_formula (
    id bigint PRIMARY KEY,
    number varchar(40) NOT NULL,
    revision integer NOT NULL CHECK (revision BETWEEN 1 AND 999999999),
    definition text NOT NULL,
    tests text NOT NULL,
    released boolean NOT NULL DEFAULT false,
    version integer NOT NULL DEFAULT 0,
    create_time timestamp NOT NULL DEFAULT now(),
    create_user bigint NOT NULL,
    update_time timestamp NOT NULL DEFAULT now(),
    update_user bigint NOT NULL,
    UNIQUE(number, revision)
);
CREATE UNIQUE INDEX uk_sys_workspace_formula_draft ON public.t_sys_workspace_formula(number) WHERE NOT released;

COMMENT ON TABLE public.t_sys_workspace_formula IS '开发平台可复用的纯计算公式版本';
COMMENT ON COLUMN public.t_sys_workspace_formula.id IS 'ID';
COMMENT ON COLUMN public.t_sys_workspace_formula.number IS '环境内的公式编码';
COMMENT ON COLUMN public.t_sys_workspace_formula.revision IS '公式业务版本，从一递增';
COMMENT ON COLUMN public.t_sys_workspace_formula.definition IS '参数、表达式和已发布公式依赖快照';
COMMENT ON COLUMN public.t_sys_workspace_formula.tests IS '仅在开发环境保存的试算用例';
COMMENT ON COLUMN public.t_sys_workspace_formula.released IS '是否已发布，已发布行禁止修改';
COMMENT ON COLUMN public.t_sys_workspace_formula.version IS '并发版本';
COMMENT ON COLUMN public.t_sys_workspace_formula.create_time IS '创建时间';
COMMENT ON COLUMN public.t_sys_workspace_formula.create_user IS '创建人ID';
COMMENT ON COLUMN public.t_sys_workspace_formula.update_time IS '修改时间';
COMMENT ON COLUMN public.t_sys_workspace_formula.update_user IS '修改人ID';

INSERT INTO public.t_sys_permission (id, name, number, feature_id, administrator_only)
VALUES (570000000000002001, '应用开发-函数目录', 'sys:development:app-workspace:formulaCatalog', 570000000000001400, true),
       (570000000000002002, '应用开发-管理公式', 'sys:development:app-workspace:formulas', 570000000000001400, true),
       (570000000000002003, '应用开发-保存公式', 'sys:development:app-workspace:saveFormula', 570000000000001400, true),
       (570000000000002004, '应用开发-发布公式', 'sys:development:app-workspace:publishFormula', 570000000000001400, true),
       (570000000000002005, '应用开发-试算函数', 'sys:development:app-workspace:simulateFormula', 570000000000001400, true);
