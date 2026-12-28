-- 平台只维护设计目录和不可变发布记录。具体业务表由发布器在同一事务创建和校验。
CREATE TABLE public.t_sys_bill_design (
    id bigint PRIMARY KEY,
    object_key varchar(120) NOT NULL UNIQUE,
    name varchar(100) NOT NULL,
    draft text NOT NULL,
    published_version integer NOT NULL DEFAULT 0 CHECK (published_version >= 0),
    feature_id bigint UNIQUE REFERENCES public.t_sys_feature(id),
    version integer NOT NULL DEFAULT 0,
    create_time timestamp NOT NULL DEFAULT now(),
    update_time timestamp NOT NULL DEFAULT now(),
    create_user bigint NOT NULL,
    update_user bigint NOT NULL,
    CHECK ((published_version = 0) = (feature_id IS NULL))
);
COMMENT ON TABLE public.t_sys_bill_design IS '单据设计草稿与发布指针';
COMMENT ON COLUMN public.t_sys_bill_design.id IS 'ID';
COMMENT ON COLUMN public.t_sys_bill_design.name IS '名称';
COMMENT ON COLUMN public.t_sys_bill_design.feature_id IS '所属功能ID';
COMMENT ON COLUMN public.t_sys_bill_design.version IS '版本号';
COMMENT ON COLUMN public.t_sys_bill_design.create_time IS '创建时间';
COMMENT ON COLUMN public.t_sys_bill_design.update_time IS '更新时间';
COMMENT ON COLUMN public.t_sys_bill_design.create_user IS '创建人';
COMMENT ON COLUMN public.t_sys_bill_design.update_user IS '修改人';
COMMENT ON COLUMN public.t_sys_bill_design.object_key IS '不可变的领域、应用、单据业务键';
COMMENT ON COLUMN public.t_sys_bill_design.draft IS '设计器草稿，允许未完成的布局';
COMMENT ON COLUMN public.t_sys_bill_design.published_version IS '当前生效版本，0 表示尚未发布';

CREATE TABLE public.t_sys_bill_release (
    id bigint PRIMARY KEY,
    design_id bigint NOT NULL REFERENCES public.t_sys_bill_design(id),
    published_version integer NOT NULL CHECK (published_version > 0),
    name varchar(100) NOT NULL,
    definition text NOT NULL,
    create_time timestamp NOT NULL DEFAULT now(),
    create_user bigint NOT NULL,
    UNIQUE (design_id, published_version)
);
COMMENT ON TABLE public.t_sys_bill_release IS '单据对象不可变发布版本与业务表归属';
COMMENT ON COLUMN public.t_sys_bill_release.id IS 'ID';
COMMENT ON COLUMN public.t_sys_bill_release.name IS '名称';
COMMENT ON COLUMN public.t_sys_bill_release.design_id IS '设计ID';
COMMENT ON COLUMN public.t_sys_bill_release.published_version IS '发布版本号';
COMMENT ON COLUMN public.t_sys_bill_release.create_time IS '创建时间';
COMMENT ON COLUMN public.t_sys_bill_release.create_user IS '创建人';
COMMENT ON COLUMN public.t_sys_bill_release.definition IS '经发布校验的对象、表列、布局、操作和插件绑定';

INSERT INTO public.t_sys_feature (id,feature_key,app_id,default_name,default_seq,description)
VALUES (570000000000000100,'sys/base/bill-design',31,'单据设计器',150,'设计、预检和发布业务单据');
INSERT INTO public.t_sys_permission (id,name,number,feature_id,administrator_only) VALUES
(570000000000000101,'单据设计器-列表','sys:base:bill-design:list',570000000000000100,true),
(570000000000000102,'单据设计器-详情','sys:base:bill-design:detail',570000000000000100,true),
(570000000000000103,'单据设计器-保存','sys:base:bill-design:save',570000000000000100,true),
(570000000000000104,'单据设计器-预检','sys:base:bill-design:plan',570000000000000100,true),
(570000000000000105,'单据设计器-发布','sys:base:bill-design:publish',570000000000000100,true),
(570000000000000106,'单据设计器-目录','sys:base:bill-design:catalog',570000000000000100,true);
INSERT INTO public.t_sys_menu (id,number,name,level,parent_id,app_id,permission_id,path,component,icon,sort,feature_id,target_type)
VALUES (570000000000000110,'bill_design','单据设计器',1,470000000000000004,31,570000000000000101,
        '/sys/base/bill-design','sys/base/bill-design','FormOutlined',50,570000000000000100,'INTERNAL_PAGE');
INSERT INTO public.t_sys_feature_data_object (id,feature_id,object_name,object_role,display_name,seq) VALUES
(570000000000000120,570000000000000100,'t_sys_bill_design','PRIMARY','单据设计草稿',10),
(570000000000000121,570000000000000100,'t_sys_bill_release','HISTORY','发布版本',20);
