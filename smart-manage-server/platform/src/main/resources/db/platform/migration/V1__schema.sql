--
-- PostgreSQL database dump
--


-- Dumped from database version 16.13
-- Dumped by pg_dump version 16.13

SET statement_timeout = 0;
SET lock_timeout = 0;
SET idle_in_transaction_session_timeout = 0;
SET client_encoding = 'UTF8';
SET standard_conforming_strings = on;
SELECT pg_catalog.set_config('search_path', '', false);
SET check_function_bodies = false;
SET xmloption = content;
SET client_min_messages = warning;
SET row_security = off;

--
-- Name: advance_user_credential_generation(); Type: FUNCTION; Schema: public; Owner: -
--

CREATE FUNCTION public.advance_user_credential_generation() RETURNS trigger
    LANGUAGE plpgsql
    AS $$
BEGIN
    IF NEW.username IS DISTINCT FROM OLD.username
        OR NEW.password IS DISTINCT FROM OLD.password
        OR NEW.password_reset IS DISTINCT FROM OLD.password_reset
        OR NEW.email IS DISTINCT FROM OLD.email
        OR NEW.email_verified_at IS DISTINCT FROM OLD.email_verified_at
        OR NEW.enabled IS DISTINCT FROM OLD.enabled
        OR NEW.credential_generation = OLD.credential_generation + 1 THEN
        NEW.credential_generation := OLD.credential_generation + 1;
        -- MyBatis-Plus 可能已经递增 NEW.version；固定 OLD+1，不能重复递增。
        NEW.version := OLD.version + 1;
    ELSE
        NEW.credential_generation := OLD.credential_generation;
    END IF;
    RETURN NEW;
END;
$$;


--
-- Name: FUNCTION advance_user_credential_generation(); Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON FUNCTION public.advance_user_credential_generation() IS '安全字段真实变化时原子推进凭据代际与编辑版本';


SET default_tablespace = '';

SET default_table_access_method = heap;

--
-- Name: qrtz_blob_triggers; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.qrtz_blob_triggers (
    sched_name character varying(120) NOT NULL,
    trigger_name character varying(200) NOT NULL,
    trigger_group character varying(200) NOT NULL,
    blob_data bytea
);


--
-- Name: qrtz_calendars; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.qrtz_calendars (
    sched_name character varying(120) NOT NULL,
    calendar_name character varying(200) NOT NULL,
    calendar bytea NOT NULL
);


--
-- Name: qrtz_cron_triggers; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.qrtz_cron_triggers (
    sched_name character varying(120) NOT NULL,
    trigger_name character varying(200) NOT NULL,
    trigger_group character varying(200) NOT NULL,
    cron_expression character varying(120) NOT NULL,
    time_zone_id character varying(80)
);


--
-- Name: qrtz_fired_triggers; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.qrtz_fired_triggers (
    sched_name character varying(120) NOT NULL,
    entry_id character varying(95) NOT NULL,
    trigger_name character varying(200) NOT NULL,
    trigger_group character varying(200) NOT NULL,
    instance_name character varying(200) NOT NULL,
    fired_time bigint NOT NULL,
    sched_time bigint NOT NULL,
    priority integer NOT NULL,
    state character varying(16) NOT NULL,
    job_name character varying(200),
    job_group character varying(200),
    is_nonconcurrent boolean,
    requests_recovery boolean
);


--
-- Name: qrtz_job_details; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.qrtz_job_details (
    sched_name character varying(120) NOT NULL,
    job_name character varying(200) NOT NULL,
    job_group character varying(200) NOT NULL,
    description character varying(250),
    job_class_name character varying(250) NOT NULL,
    is_durable boolean NOT NULL,
    is_nonconcurrent boolean NOT NULL,
    is_update_data boolean NOT NULL,
    requests_recovery boolean NOT NULL,
    job_data bytea
);


--
-- Name: qrtz_locks; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.qrtz_locks (
    sched_name character varying(120) NOT NULL,
    lock_name character varying(40) NOT NULL
);


--
-- Name: qrtz_paused_trigger_grps; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.qrtz_paused_trigger_grps (
    sched_name character varying(120) NOT NULL,
    trigger_group character varying(200) NOT NULL
);


--
-- Name: qrtz_scheduler_state; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.qrtz_scheduler_state (
    sched_name character varying(120) NOT NULL,
    instance_name character varying(200) NOT NULL,
    last_checkin_time bigint NOT NULL,
    checkin_interval bigint NOT NULL
);


--
-- Name: qrtz_simple_triggers; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.qrtz_simple_triggers (
    sched_name character varying(120) NOT NULL,
    trigger_name character varying(200) NOT NULL,
    trigger_group character varying(200) NOT NULL,
    repeat_count bigint NOT NULL,
    repeat_interval bigint NOT NULL,
    times_triggered bigint NOT NULL
);


--
-- Name: qrtz_simprop_triggers; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.qrtz_simprop_triggers (
    sched_name character varying(120) NOT NULL,
    trigger_name character varying(200) NOT NULL,
    trigger_group character varying(200) NOT NULL,
    str_prop_1 character varying(512),
    str_prop_2 character varying(512),
    str_prop_3 character varying(512),
    int_prop_1 integer,
    int_prop_2 integer,
    long_prop_1 bigint,
    long_prop_2 bigint,
    dec_prop_1 numeric(13,4),
    dec_prop_2 numeric(13,4),
    bool_prop_1 boolean,
    bool_prop_2 boolean
);


--
-- Name: qrtz_triggers; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.qrtz_triggers (
    sched_name character varying(120) NOT NULL,
    trigger_name character varying(200) NOT NULL,
    trigger_group character varying(200) NOT NULL,
    job_name character varying(200) NOT NULL,
    job_group character varying(200) NOT NULL,
    description character varying(250),
    next_fire_time bigint,
    prev_fire_time bigint,
    priority integer,
    trigger_state character varying(16) NOT NULL,
    trigger_type character varying(8) NOT NULL,
    start_time bigint NOT NULL,
    end_time bigint,
    calendar_name character varying(200),
    misfire_instr smallint,
    job_data bytea
);


--
-- Name: t_sys_app; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.t_sys_app (
    id bigint NOT NULL,
    name character varying(255) NOT NULL,
    number character varying(255) NOT NULL,
    icon character varying(255) NOT NULL,
    seq integer DEFAULT 99,
    description character varying(255),
    domain_id bigint NOT NULL,
    enabled boolean DEFAULT true NOT NULL,
    create_time timestamp without time zone DEFAULT now(),
    update_time timestamp without time zone DEFAULT now(),
    icon_color character varying(32),
    create_user bigint,
    update_user bigint,
    version integer DEFAULT 0 NOT NULL,
    CONSTRAINT ck_app_number_builtin_inbox CHECK (((number)::text <> 'builtin:inbox'::text))
);


--
-- Name: TABLE t_sys_app; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON TABLE public.t_sys_app IS '应用';


--
-- Name: COLUMN t_sys_app.id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_app.id IS 'ID';


--
-- Name: COLUMN t_sys_app.name; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_app.name IS '名称';


--
-- Name: COLUMN t_sys_app.number; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_app.number IS '编码';


--
-- Name: COLUMN t_sys_app.icon; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_app.icon IS '图标';


--
-- Name: COLUMN t_sys_app.seq; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_app.seq IS '排序';


--
-- Name: COLUMN t_sys_app.description; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_app.description IS '描述';


--
-- Name: COLUMN t_sys_app.domain_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_app.domain_id IS '所属领域ID';


--
-- Name: COLUMN t_sys_app.enabled; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_app.enabled IS '启用状态';


--
-- Name: COLUMN t_sys_app.create_time; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_app.create_time IS '创建时间';


--
-- Name: COLUMN t_sys_app.update_time; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_app.update_time IS '更新时间';


--
-- Name: COLUMN t_sys_app.icon_color; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_app.icon_color IS '图标颜色';


--
-- Name: COLUMN t_sys_app.create_user; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_app.create_user IS '创建人';


--
-- Name: COLUMN t_sys_app.update_user; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_app.update_user IS '修改人';


--
-- Name: COLUMN t_sys_app.version; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_app.version IS '乐观锁版本号';


--
-- Name: t_sys_attachment; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.t_sys_attachment (
    id bigint NOT NULL,
    original_name character varying(500) NOT NULL,
    file_size bigint,
    mime_type character varying(200),
    file_ext character varying(50),
    storage_type character varying(20) NOT NULL,
    create_time timestamp without time zone,
    update_time timestamp without time zone,
    create_user bigint,
    update_user bigint,
    object_key text NOT NULL,
    status character varying(30) NOT NULL,
    upload_session_id character varying(64),
    expires_at timestamp without time zone,
    sha256 character varying(64),
    CONSTRAINT ck_sys_attachment_status CHECK (((status)::text = ANY ((ARRAY['TEMP'::character varying, 'ACTIVE'::character varying, 'PENDING_DELETE'::character varying, 'DELETED'::character varying])::text[])))
);


--
-- Name: TABLE t_sys_attachment; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON TABLE public.t_sys_attachment IS '附件';


--
-- Name: COLUMN t_sys_attachment.id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_attachment.id IS 'ID';


--
-- Name: COLUMN t_sys_attachment.original_name; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_attachment.original_name IS '原始文件名';


--
-- Name: COLUMN t_sys_attachment.file_size; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_attachment.file_size IS '文件大小';


--
-- Name: COLUMN t_sys_attachment.mime_type; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_attachment.mime_type IS 'MIME类型';


--
-- Name: COLUMN t_sys_attachment.file_ext; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_attachment.file_ext IS '文件扩展名';


--
-- Name: COLUMN t_sys_attachment.storage_type; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_attachment.storage_type IS '存储方式';


--
-- Name: COLUMN t_sys_attachment.create_time; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_attachment.create_time IS '创建时间';


--
-- Name: COLUMN t_sys_attachment.update_time; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_attachment.update_time IS '更新时间';


--
-- Name: COLUMN t_sys_attachment.create_user; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_attachment.create_user IS '创建人';


--
-- Name: COLUMN t_sys_attachment.update_user; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_attachment.update_user IS '修改人';


--
-- Name: COLUMN t_sys_attachment.object_key; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_attachment.object_key IS '稳定对象键或兼容存储定位键';


--
-- Name: COLUMN t_sys_attachment.status; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_attachment.status IS '生命周期状态';


--
-- Name: COLUMN t_sys_attachment.upload_session_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_attachment.upload_session_id IS '上传会话ID';


--
-- Name: COLUMN t_sys_attachment.expires_at; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_attachment.expires_at IS '临时附件过期时间';


--
-- Name: COLUMN t_sys_attachment.sha256; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_attachment.sha256 IS '文件SHA-256摘要';


--
-- Name: t_sys_attachment_config; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.t_sys_attachment_config (
    id bigint NOT NULL,
    max_upload_bytes bigint NOT NULL,
    allowed_extensions character varying(2000) NOT NULL,
    allowed_mime_types character varying(2000) NOT NULL,
    temp_expire_hours integer NOT NULL,
    version integer DEFAULT 0 NOT NULL,
    create_time timestamp without time zone DEFAULT now(),
    update_time timestamp without time zone,
    create_user bigint,
    update_user bigint,
    CONSTRAINT ck_sys_attachment_config_max_upload_bytes CHECK ((max_upload_bytes > 0)),
    CONSTRAINT ck_sys_attachment_config_temp_expire_hours CHECK (((temp_expire_hours >= 1) AND (temp_expire_hours <= 168)))
);


--
-- Name: TABLE t_sys_attachment_config; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON TABLE public.t_sys_attachment_config IS '附件全局限制配置';


--
-- Name: COLUMN t_sys_attachment_config.id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_attachment_config.id IS 'ID';


--
-- Name: COLUMN t_sys_attachment_config.max_upload_bytes; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_attachment_config.max_upload_bytes IS '单文件最大字节数';


--
-- Name: COLUMN t_sys_attachment_config.allowed_extensions; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_attachment_config.allowed_extensions IS '允许扩展名，逗号分隔';


--
-- Name: COLUMN t_sys_attachment_config.allowed_mime_types; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_attachment_config.allowed_mime_types IS '允许MIME类型，逗号分隔';


--
-- Name: COLUMN t_sys_attachment_config.temp_expire_hours; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_attachment_config.temp_expire_hours IS '临时附件有效小时数';


--
-- Name: COLUMN t_sys_attachment_config.version; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_attachment_config.version IS '乐观锁版本号';


--
-- Name: COLUMN t_sys_attachment_config.create_time; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_attachment_config.create_time IS '创建时间';


--
-- Name: COLUMN t_sys_attachment_config.update_time; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_attachment_config.update_time IS '更新时间';


--
-- Name: COLUMN t_sys_attachment_config.create_user; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_attachment_config.create_user IS '创建人';


--
-- Name: COLUMN t_sys_attachment_config.update_user; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_attachment_config.update_user IS '修改人';


--
-- Name: t_sys_basic_data_category; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.t_sys_basic_data_category (
    id bigint NOT NULL,
    number character varying(64) NOT NULL,
    name character varying(128) NOT NULL,
    description character varying(255),
    enabled boolean DEFAULT true NOT NULL,
    create_time timestamp without time zone,
    update_time timestamp without time zone,
    create_user bigint,
    update_user bigint,
    version integer DEFAULT 0 NOT NULL,
    domain_id bigint NOT NULL,
    system_preset boolean DEFAULT false NOT NULL,
    number_mode character varying(20) DEFAULT 'AUTO_DEFAULT'::character varying NOT NULL,
    number_rule_key character varying(200) DEFAULT 'sys/base/basic-data-item'::character varying NOT NULL,
    CONSTRAINT ck_basic_data_category_number_mode CHECK (((number_mode)::text = ANY ((ARRAY['MANUAL'::character varying, 'AUTO_LOCKED'::character varying, 'AUTO_DEFAULT'::character varying])::text[])))
);


--
-- Name: TABLE t_sys_basic_data_category; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON TABLE public.t_sys_basic_data_category IS '基础资料分类';


--
-- Name: COLUMN t_sys_basic_data_category.id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_basic_data_category.id IS 'ID';


--
-- Name: COLUMN t_sys_basic_data_category.number; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_basic_data_category.number IS '编码';


--
-- Name: COLUMN t_sys_basic_data_category.name; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_basic_data_category.name IS '名称';


--
-- Name: COLUMN t_sys_basic_data_category.description; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_basic_data_category.description IS '描述';


--
-- Name: COLUMN t_sys_basic_data_category.enabled; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_basic_data_category.enabled IS '启用状态';


--
-- Name: COLUMN t_sys_basic_data_category.create_time; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_basic_data_category.create_time IS '创建时间';


--
-- Name: COLUMN t_sys_basic_data_category.update_time; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_basic_data_category.update_time IS '更新时间';


--
-- Name: COLUMN t_sys_basic_data_category.create_user; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_basic_data_category.create_user IS '创建人';


--
-- Name: COLUMN t_sys_basic_data_category.update_user; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_basic_data_category.update_user IS '修改人';


--
-- Name: COLUMN t_sys_basic_data_category.version; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_basic_data_category.version IS '乐观锁版本号';


--
-- Name: COLUMN t_sys_basic_data_category.domain_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_basic_data_category.domain_id IS '所属领域ID';


--
-- Name: COLUMN t_sys_basic_data_category.system_preset; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_basic_data_category.system_preset IS '是否系统预置';


--
-- Name: COLUMN t_sys_basic_data_category.number_mode; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_basic_data_category.number_mode IS '节点编号模式：MANUAL人工、AUTO_LOCKED自动锁定、AUTO_DEFAULT留空自动';


--
-- Name: COLUMN t_sys_basic_data_category.number_rule_key; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_basic_data_category.number_rule_key IS '节点编号规则键';


--
-- Name: t_sys_basic_data_item; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.t_sys_basic_data_item (
    id bigint NOT NULL,
    category_id bigint NOT NULL,
    number character varying(64) NOT NULL,
    name character varying(128) NOT NULL,
    sort integer DEFAULT 0 NOT NULL,
    enabled boolean DEFAULT true NOT NULL,
    create_time timestamp without time zone,
    update_time timestamp without time zone,
    create_user bigint,
    update_user bigint,
    parent_id bigint,
    description character varying(255),
    system_preset boolean DEFAULT false NOT NULL,
    level integer DEFAULT 1 NOT NULL,
    number_path character varying(1000) NOT NULL,
    name_path character varying(2000) NOT NULL,
    is_leaf boolean DEFAULT true NOT NULL,
    mutex integer DEFAULT 0 NOT NULL,
    version integer DEFAULT 0 NOT NULL,
    CONSTRAINT ck_basic_data_item_level CHECK ((level >= 1))
);


--
-- Name: TABLE t_sys_basic_data_item; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON TABLE public.t_sys_basic_data_item IS '基础资料节点';


--
-- Name: COLUMN t_sys_basic_data_item.id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_basic_data_item.id IS 'ID';


--
-- Name: COLUMN t_sys_basic_data_item.category_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_basic_data_item.category_id IS '基础资料分类ID';


--
-- Name: COLUMN t_sys_basic_data_item.number; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_basic_data_item.number IS '选项编码，在同一基础数据下唯一';


--
-- Name: COLUMN t_sys_basic_data_item.name; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_basic_data_item.name IS '选项显示名称';


--
-- Name: COLUMN t_sys_basic_data_item.sort; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_basic_data_item.sort IS '排序';


--
-- Name: COLUMN t_sys_basic_data_item.enabled; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_basic_data_item.enabled IS '启用状态';


--
-- Name: COLUMN t_sys_basic_data_item.create_time; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_basic_data_item.create_time IS '创建时间';


--
-- Name: COLUMN t_sys_basic_data_item.update_time; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_basic_data_item.update_time IS '更新时间';


--
-- Name: COLUMN t_sys_basic_data_item.create_user; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_basic_data_item.create_user IS '创建人';


--
-- Name: COLUMN t_sys_basic_data_item.update_user; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_basic_data_item.update_user IS '修改人';


--
-- Name: COLUMN t_sys_basic_data_item.parent_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_basic_data_item.parent_id IS '上级基础资料ID';


--
-- Name: COLUMN t_sys_basic_data_item.description; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_basic_data_item.description IS '描述';


--
-- Name: COLUMN t_sys_basic_data_item.system_preset; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_basic_data_item.system_preset IS '是否系统预置';


--
-- Name: COLUMN t_sys_basic_data_item.level; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_basic_data_item.level IS '级次';


--
-- Name: COLUMN t_sys_basic_data_item.number_path; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_basic_data_item.number_path IS '长编码';


--
-- Name: COLUMN t_sys_basic_data_item.name_path; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_basic_data_item.name_path IS '长名称';


--
-- Name: COLUMN t_sys_basic_data_item.is_leaf; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_basic_data_item.is_leaf IS '是否叶子节点';


--
-- Name: COLUMN t_sys_basic_data_item.mutex; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_basic_data_item.mutex IS '乐观锁版本号';


--
-- Name: COLUMN t_sys_basic_data_item.version; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_basic_data_item.version IS '乐观锁版本号';


--
-- Name: t_sys_biz_attachment; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.t_sys_biz_attachment (
    id bigint NOT NULL,
    biz_type character varying(100) NOT NULL,
    biz_id character varying(64),
    attachment_id bigint NOT NULL,
    sort integer DEFAULT 0,
    create_time timestamp without time zone,
    update_time timestamp without time zone,
    create_user bigint,
    update_user bigint,
    remark character varying(500)
);


--
-- Name: TABLE t_sys_biz_attachment; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON TABLE public.t_sys_biz_attachment IS '业务附件关联';


--
-- Name: COLUMN t_sys_biz_attachment.id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_biz_attachment.id IS 'ID';


--
-- Name: COLUMN t_sys_biz_attachment.biz_type; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_biz_attachment.biz_type IS '业务类型';


--
-- Name: COLUMN t_sys_biz_attachment.biz_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_biz_attachment.biz_id IS '业务ID';


--
-- Name: COLUMN t_sys_biz_attachment.attachment_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_biz_attachment.attachment_id IS '附件ID';


--
-- Name: COLUMN t_sys_biz_attachment.sort; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_biz_attachment.sort IS '排序';


--
-- Name: COLUMN t_sys_biz_attachment.create_time; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_biz_attachment.create_time IS '创建时间';


--
-- Name: COLUMN t_sys_biz_attachment.update_time; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_biz_attachment.update_time IS '更新时间';


--
-- Name: COLUMN t_sys_biz_attachment.create_user; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_biz_attachment.create_user IS '创建人';


--
-- Name: COLUMN t_sys_biz_attachment.update_user; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_biz_attachment.update_user IS '修改人';


--
-- Name: COLUMN t_sys_biz_attachment.remark; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_biz_attachment.remark IS '附件备注';


--
-- Name: t_sys_domain; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.t_sys_domain (
    id bigint NOT NULL,
    name character varying(255) NOT NULL,
    number character varying(255) NOT NULL,
    seq integer DEFAULT 99,
    enabled boolean DEFAULT true NOT NULL,
    create_time timestamp without time zone DEFAULT now(),
    update_time timestamp without time zone DEFAULT now(),
    create_user bigint,
    update_user bigint,
    version integer DEFAULT 0 NOT NULL
);


--
-- Name: TABLE t_sys_domain; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON TABLE public.t_sys_domain IS '领域目录';


--
-- Name: COLUMN t_sys_domain.id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_domain.id IS 'ID';


--
-- Name: COLUMN t_sys_domain.name; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_domain.name IS '名称';


--
-- Name: COLUMN t_sys_domain.number; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_domain.number IS '编码';


--
-- Name: COLUMN t_sys_domain.seq; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_domain.seq IS '排序';


--
-- Name: COLUMN t_sys_domain.enabled; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_domain.enabled IS '启用状态';


--
-- Name: COLUMN t_sys_domain.create_time; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_domain.create_time IS '创建时间';


--
-- Name: COLUMN t_sys_domain.update_time; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_domain.update_time IS '更新时间';


--
-- Name: COLUMN t_sys_domain.create_user; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_domain.create_user IS '创建人';


--
-- Name: COLUMN t_sys_domain.update_user; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_domain.update_user IS '修改人';


--
-- Name: COLUMN t_sys_domain.version; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_domain.version IS '乐观锁版本号';


--
-- Name: t_sys_email_account; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.t_sys_email_account (
    id bigint NOT NULL,
    number character varying(64) NOT NULL,
    name character varying(100) NOT NULL,
    host character varying(255) NOT NULL,
    port integer NOT NULL,
    security_mode character varying(16) NOT NULL,
    username character varying(255) NOT NULL,
    password_cipher text NOT NULL,
    from_address character varying(320) NOT NULL,
    from_name character varying(100),
    reply_to character varying(320),
    enabled boolean DEFAULT false NOT NULL,
    default_account boolean DEFAULT false NOT NULL,
    allow_manual boolean DEFAULT false NOT NULL,
    connection_timeout_ms integer DEFAULT 10000 NOT NULL,
    read_timeout_ms integer DEFAULT 10000 NOT NULL,
    description character varying(500),
    create_time timestamp without time zone,
    update_time timestamp without time zone,
    create_user bigint,
    update_user bigint,
    version integer DEFAULT 0 NOT NULL,
    CONSTRAINT ck_sys_email_account_port CHECK (((port >= 1) AND (port <= 65535))),
    CONSTRAINT ck_sys_email_account_security CHECK (((security_mode)::text = ANY ((ARRAY['NONE'::character varying, 'STARTTLS'::character varying, 'SSL_TLS'::character varying])::text[]))),
    CONSTRAINT ck_sys_email_account_timeout CHECK ((((connection_timeout_ms >= 1000) AND (connection_timeout_ms <= 60000)) AND ((read_timeout_ms >= 1000) AND (read_timeout_ms <= 60000))))
);


--
-- Name: TABLE t_sys_email_account; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON TABLE public.t_sys_email_account IS 'SMTP 发信账号';


--
-- Name: COLUMN t_sys_email_account.password_cipher; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_email_account.password_cipher IS 'SMTP 密码或授权码的 SM4/GCM 密文';


--
-- Name: COLUMN t_sys_email_account.default_account; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_email_account.default_account IS '是否为全局默认发信账号';


--
-- Name: COLUMN t_sys_email_account.allow_manual; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_email_account.allow_manual IS '是否允许管理员手工选择';


--
-- Name: t_sys_email_attempt; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.t_sys_email_attempt (
    id bigint NOT NULL,
    task_id bigint NOT NULL,
    attempt_no integer NOT NULL,
    status character varying(20) NOT NULL,
    started_time timestamp without time zone NOT NULL,
    completed_time timestamp without time zone,
    error_category character varying(50),
    error_message character varying(1000),
    instance_id character varying(100),
    trace_id character varying(64),
    create_time timestamp without time zone,
    CONSTRAINT ck_sys_email_attempt_status CHECK (((status)::text = ANY ((ARRAY['SENDING'::character varying, 'SUCCESS'::character varying, 'FAILED'::character varying, 'UNKNOWN'::character varying, 'CANCELLED'::character varying])::text[])))
);


--
-- Name: TABLE t_sys_email_attempt; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON TABLE public.t_sys_email_attempt IS '邮件每次 SMTP 投递尝试记录';


--
-- Name: t_sys_email_task; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.t_sys_email_task (
    id bigint NOT NULL,
    scene_key character varying(100) NOT NULL,
    idempotency_key character varying(200) NOT NULL,
    request_digest character varying(64),
    valid_until timestamp without time zone,
    issuance_scope character varying(64),
    source_task_id bigint,
    account_id bigint NOT NULL,
    account_number character varying(64) NOT NULL,
    from_address character varying(320) NOT NULL,
    from_name character varying(100),
    to_addresses text NOT NULL,
    cc_addresses text,
    bcc_addresses text,
    subject character varying(300) NOT NULL,
    html_body text NOT NULL,
    text_body text,
    status character varying(20) NOT NULL,
    attempt_count integer DEFAULT 0 NOT NULL,
    max_attempts integer DEFAULT 3 NOT NULL,
    next_attempt_time timestamp without time zone,
    started_time timestamp without time zone,
    completed_time timestamp without time zone,
    error_category character varying(50),
    error_message character varying(1000),
    trace_id character varying(64),
    create_time timestamp without time zone,
    update_time timestamp without time zone,
    create_user bigint,
    update_user bigint,
    version integer DEFAULT 0 NOT NULL,
    sensitive_content boolean DEFAULT false NOT NULL,
    html_body_cipher text,
    text_body_cipher text,
    CONSTRAINT ck_sys_email_task_attempt CHECK (((attempt_count >= 0) AND ((max_attempts >= 1) AND (max_attempts <= 10)))),
    CONSTRAINT ck_sys_email_task_status CHECK (((status)::text = ANY ((ARRAY['PENDING'::character varying, 'SENDING'::character varying, 'SUCCESS'::character varying, 'RETRY_WAIT'::character varying, 'FAILED'::character varying, 'UNKNOWN'::character varying, 'CANCELLED'::character varying])::text[])))
);


--
-- Name: TABLE t_sys_email_task; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON TABLE public.t_sys_email_task IS '邮件持久化投递任务';


--
-- Name: COLUMN t_sys_email_task.idempotency_key; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_email_task.idempotency_key IS '业务幂等键';
COMMENT ON COLUMN public.t_sys_email_task.request_digest IS '管理员发信或重发请求参数摘要';
COMMENT ON COLUMN public.t_sys_email_task.valid_until IS '时效性邮件的绝对失效时间';
COMMENT ON COLUMN public.t_sys_email_task.issuance_scope IS '验证码签发范围标识，不含验证码';


--
-- Name: COLUMN t_sys_email_task.to_addresses; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_email_task.to_addresses IS 'JSON 格式收件人地址快照';


--
-- Name: COLUMN t_sys_email_task.status; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_email_task.status IS 'PENDING/SENDING/SUCCESS/RETRY_WAIT/FAILED/UNKNOWN/CANCELLED';


--
-- Name: COLUMN t_sys_email_task.sensitive_content; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_email_task.sensitive_content IS '是否为敏感正文';


--
-- Name: COLUMN t_sys_email_task.html_body_cipher; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_email_task.html_body_cipher IS '敏感HTML正文密文';


--
-- Name: COLUMN t_sys_email_task.text_body_cipher; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_email_task.text_body_cipher IS '敏感纯文本正文密文';


--
-- Name: t_sys_feature; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.t_sys_feature (
    id bigint NOT NULL,
    feature_key character varying(200) NOT NULL,
    app_id bigint NOT NULL,
    default_name character varying(100) NOT NULL,
    custom_name character varying(100),
    default_seq integer DEFAULT 99 NOT NULL,
    custom_seq integer,
    description character varying(500),
    visible boolean DEFAULT true NOT NULL,
    source character varying(20) DEFAULT 'SYSTEM'::character varying NOT NULL,
    create_time timestamp without time zone,
    update_time timestamp without time zone,
    create_user bigint,
    update_user bigint,
    version integer DEFAULT 0 NOT NULL,
    CONSTRAINT ck_sys_feature_source CHECK (((source)::text = ANY ((ARRAY['SYSTEM'::character varying, 'PLUGIN'::character varying, 'EXTERNAL'::character varying])::text[])))
);


--
-- Name: TABLE t_sys_feature; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON TABLE public.t_sys_feature IS '系统功能目录';


--
-- Name: COLUMN t_sys_feature.id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_feature.id IS 'ID';


--
-- Name: COLUMN t_sys_feature.feature_key; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_feature.feature_key IS '稳定功能键';


--
-- Name: COLUMN t_sys_feature.app_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_feature.app_id IS '所属应用ID';


--
-- Name: COLUMN t_sys_feature.default_name; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_feature.default_name IS '系统默认名称';


--
-- Name: COLUMN t_sys_feature.custom_name; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_feature.custom_name IS '管理员自定义名称';


--
-- Name: COLUMN t_sys_feature.default_seq; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_feature.default_seq IS '系统默认排序';


--
-- Name: COLUMN t_sys_feature.custom_seq; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_feature.custom_seq IS '管理员自定义排序';


--
-- Name: COLUMN t_sys_feature.description; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_feature.description IS '描述';


--
-- Name: COLUMN t_sys_feature.visible; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_feature.visible IS '是否在功能目录中可见';


--
-- Name: COLUMN t_sys_feature.source; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_feature.source IS '来源';


--
-- Name: COLUMN t_sys_feature.create_time; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_feature.create_time IS '创建时间';


--
-- Name: COLUMN t_sys_feature.update_time; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_feature.update_time IS '更新时间';


--
-- Name: COLUMN t_sys_feature.create_user; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_feature.create_user IS '创建人';


--
-- Name: COLUMN t_sys_feature.update_user; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_feature.update_user IS '修改人';


--
-- Name: COLUMN t_sys_feature.version; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_feature.version IS '乐观锁版本号';


--
-- Name: t_sys_feature_data_object; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.t_sys_feature_data_object (
    id bigint NOT NULL,
    feature_id bigint NOT NULL,
    schema_name character varying(63) DEFAULT 'public'::character varying NOT NULL,
    object_name character varying(63) NOT NULL,
    object_type character varying(30) DEFAULT 'TABLE'::character varying NOT NULL,
    object_role character varying(20) NOT NULL,
    display_name character varying(100),
    seq integer DEFAULT 99 NOT NULL,
    CONSTRAINT ck_sys_feature_data_object_role CHECK (((object_role)::text = ANY ((ARRAY['PRIMARY'::character varying, 'DETAIL'::character varying, 'RELATION'::character varying, 'HISTORY'::character varying, 'LOG'::character varying])::text[]))),
    CONSTRAINT ck_sys_feature_data_object_type CHECK (((object_type)::text = ANY ((ARRAY['TABLE'::character varying, 'PARTITIONED_TABLE'::character varying, 'VIEW'::character varying, 'MATERIALIZED_VIEW'::character varying, 'FOREIGN_TABLE'::character varying])::text[])))
);


COMMENT ON TABLE public.t_sys_feature_data_object IS '功能关联数据对象';


COMMENT ON COLUMN public.t_sys_feature_data_object.id IS 'ID';


COMMENT ON COLUMN public.t_sys_feature_data_object.feature_id IS '所属功能ID';


COMMENT ON COLUMN public.t_sys_feature_data_object.schema_name IS '数据库模式名';


COMMENT ON COLUMN public.t_sys_feature_data_object.object_name IS '数据对象名';


COMMENT ON COLUMN public.t_sys_feature_data_object.object_type IS '对象类型';


COMMENT ON COLUMN public.t_sys_feature_data_object.object_role IS '对象角色';


COMMENT ON COLUMN public.t_sys_feature_data_object.display_name IS '显示名称';


COMMENT ON COLUMN public.t_sys_feature_data_object.seq IS '排序';


--
-- Name: t_sys_file_artifact; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.t_sys_file_artifact (
    id bigint NOT NULL,
    purpose character varying(50) NOT NULL,
    owner_user_id bigint NOT NULL,
    original_name character varying(255) NOT NULL,
    storage_type character varying(20) NOT NULL,
    object_key character varying(1000) NOT NULL,
    mime_type character varying(200) NOT NULL,
    file_size bigint NOT NULL,
    status character varying(30) NOT NULL,
    expires_at timestamp without time zone NOT NULL,
    download_count integer DEFAULT 0 NOT NULL,
    max_downloads integer,
    create_time timestamp without time zone,
    update_time timestamp without time zone,
    create_user bigint,
    update_user bigint,
    version integer DEFAULT 0 NOT NULL,
    download_claim_token character varying(64),
    download_claimed_at timestamp without time zone,
    CONSTRAINT ck_sys_file_artifact_download_claim CHECK (((((status)::text = 'DOWNLOADING'::text) AND (download_claim_token IS NOT NULL) AND (download_claimed_at IS NOT NULL)) OR (((status)::text <> 'DOWNLOADING'::text) AND (download_claim_token IS NULL) AND (download_claimed_at IS NULL)))),
    CONSTRAINT ck_sys_file_artifact_download_count CHECK ((download_count >= 0)),
    CONSTRAINT ck_sys_file_artifact_size CHECK ((file_size >= 0)),
    CONSTRAINT ck_sys_file_artifact_status CHECK (((status)::text = ANY ((ARRAY['ACTIVE'::character varying, 'DOWNLOADING'::character varying, 'PENDING_DELETE'::character varying, 'DELETED'::character varying])::text[])))
);


--
-- Name: TABLE t_sys_file_artifact; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON TABLE public.t_sys_file_artifact IS '受管理文件制品';


--
-- Name: COLUMN t_sys_file_artifact.id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_file_artifact.id IS 'ID';


--
-- Name: COLUMN t_sys_file_artifact.purpose; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_file_artifact.purpose IS '受控文件用途';


--
-- Name: COLUMN t_sys_file_artifact.owner_user_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_file_artifact.owner_user_id IS '所有者用户ID';


--
-- Name: COLUMN t_sys_file_artifact.original_name; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_file_artifact.original_name IS '原始文件名';


--
-- Name: COLUMN t_sys_file_artifact.storage_type; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_file_artifact.storage_type IS '存储类型';


--
-- Name: COLUMN t_sys_file_artifact.object_key; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_file_artifact.object_key IS '对象键';


--
-- Name: COLUMN t_sys_file_artifact.mime_type; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_file_artifact.mime_type IS '媒体类型';


--
-- Name: COLUMN t_sys_file_artifact.file_size; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_file_artifact.file_size IS '文件大小';


--
-- Name: COLUMN t_sys_file_artifact.status; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_file_artifact.status IS '生命周期状态';


--
-- Name: COLUMN t_sys_file_artifact.expires_at; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_file_artifact.expires_at IS '过期时间';


--
-- Name: COLUMN t_sys_file_artifact.download_count; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_file_artifact.download_count IS '已下载次数';


--
-- Name: COLUMN t_sys_file_artifact.max_downloads; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_file_artifact.max_downloads IS '最大下载次数';


--
-- Name: COLUMN t_sys_file_artifact.create_time; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_file_artifact.create_time IS '创建时间';


--
-- Name: COLUMN t_sys_file_artifact.update_time; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_file_artifact.update_time IS '更新时间';


--
-- Name: COLUMN t_sys_file_artifact.create_user; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_file_artifact.create_user IS '创建人';


--
-- Name: COLUMN t_sys_file_artifact.update_user; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_file_artifact.update_user IS '修改人';


--
-- Name: COLUMN t_sys_file_artifact.version; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_file_artifact.version IS '乐观锁版本号';


--
-- Name: COLUMN t_sys_file_artifact.download_claim_token; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_file_artifact.download_claim_token IS '下载资格声明令牌';


--
-- Name: COLUMN t_sys_file_artifact.download_claimed_at; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_file_artifact.download_claimed_at IS '下载资格声明时间';


--
-- Name: t_sys_file_config; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.t_sys_file_config (
    id bigint NOT NULL,
    storage_type character varying(20) DEFAULT 'LOCAL'::character varying NOT NULL,
    local_dir character varying(500),
    ftp_host character varying(200),
    ftp_port integer DEFAULT 21,
    ftp_username character varying(200),
    ftp_dir character varying(500),
    ftp_passive_mode boolean DEFAULT true,
    create_time timestamp without time zone,
    update_time timestamp without time zone,
    create_user bigint,
    update_user bigint,
    ftp_password_cipher character varying(1000),
    version integer DEFAULT 0 NOT NULL,
    s3_endpoint character varying(500),
    s3_region character varying(100),
    s3_bucket character varying(255),
    s3_access_key character varying(255),
    s3_secret_key_cipher text,
    s3_path_style boolean DEFAULT true NOT NULL
);


--
-- Name: TABLE t_sys_file_config; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON TABLE public.t_sys_file_config IS '文件存储配置';


--
-- Name: COLUMN t_sys_file_config.id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_file_config.id IS 'ID';


--
-- Name: COLUMN t_sys_file_config.storage_type; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_file_config.storage_type IS '存储方式';


--
-- Name: COLUMN t_sys_file_config.local_dir; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_file_config.local_dir IS '本地存储目录';


--
-- Name: COLUMN t_sys_file_config.ftp_host; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_file_config.ftp_host IS 'FTP主机';


--
-- Name: COLUMN t_sys_file_config.ftp_port; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_file_config.ftp_port IS 'FTP端口';


--
-- Name: COLUMN t_sys_file_config.ftp_username; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_file_config.ftp_username IS 'FTP用户名';


--
-- Name: COLUMN t_sys_file_config.ftp_dir; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_file_config.ftp_dir IS 'FTP目录';


--
-- Name: COLUMN t_sys_file_config.ftp_passive_mode; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_file_config.ftp_passive_mode IS 'FTP被动模式';


--
-- Name: COLUMN t_sys_file_config.create_time; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_file_config.create_time IS '创建时间';


--
-- Name: COLUMN t_sys_file_config.update_time; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_file_config.update_time IS '更新时间';


--
-- Name: COLUMN t_sys_file_config.create_user; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_file_config.create_user IS '创建人';


--
-- Name: COLUMN t_sys_file_config.update_user; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_file_config.update_user IS '修改人';


--
-- Name: COLUMN t_sys_file_config.ftp_password_cipher; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_file_config.ftp_password_cipher IS 'FTP密码密文';


--
-- Name: COLUMN t_sys_file_config.version; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_file_config.version IS '乐观锁版本号';


--
-- Name: COLUMN t_sys_file_config.s3_endpoint; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_file_config.s3_endpoint IS 'S3兼容服务地址';


--
-- Name: COLUMN t_sys_file_config.s3_region; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_file_config.s3_region IS 'S3区域';


--
-- Name: COLUMN t_sys_file_config.s3_bucket; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_file_config.s3_bucket IS 'S3私有Bucket';


--
-- Name: COLUMN t_sys_file_config.s3_access_key; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_file_config.s3_access_key IS 'S3 Access Key';


--
-- Name: COLUMN t_sys_file_config.s3_secret_key_cipher; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_file_config.s3_secret_key_cipher IS 'S3 Secret Key密文';


--
-- Name: COLUMN t_sys_file_config.s3_path_style; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_file_config.s3_path_style IS '是否使用Path Style';


--
-- Name: t_sys_inbox_message; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.t_sys_inbox_message (
    id bigint NOT NULL,
    scene_key character varying(100) NOT NULL,
    idempotency_key character varying(200) NOT NULL,
    title character varying(200) NOT NULL,
    content text NOT NULL,
    level character varying(20) DEFAULT 'NORMAL'::character varying NOT NULL,
    status character varying(20) DEFAULT 'DRAFT'::character varying NOT NULL,
    sender_user_id bigint,
    drafter_name character varying(100),
    sender_name character varying(100),
    audience_type character varying(30) DEFAULT 'ALL_ENABLED_USERS'::character varying NOT NULL,
    recipient_count bigint DEFAULT 0 NOT NULL,
    publish_time timestamp without time zone,
    expire_time timestamp without time zone NOT NULL,
    resource_type character varying(100),
    resource_id character varying(100),
    action_code character varying(50),
    action_payload text,
    attempt_count integer DEFAULT 0 NOT NULL,
    claimed_time timestamp without time zone,
    error_message character varying(1000),
    create_time timestamp without time zone NOT NULL,
    update_time timestamp without time zone,
    create_user bigint,
    update_user bigint,
    version integer DEFAULT 0 NOT NULL,
    CONSTRAINT ck_sys_inbox_message_audience CHECK (((audience_type)::text = ANY ((ARRAY['ALL_ENABLED_USERS'::character varying, 'USERS'::character varying])::text[]))),
    CONSTRAINT ck_sys_inbox_message_expire CHECK ((expire_time > create_time)),
    CONSTRAINT ck_sys_inbox_message_level CHECK (((level)::text = ANY ((ARRAY['NORMAL'::character varying, 'IMPORTANT'::character varying, 'URGENT'::character varying])::text[]))),
    CONSTRAINT ck_sys_inbox_message_publish_time CHECK (((((status)::text = 'PUBLISHED'::text) AND (publish_time IS NOT NULL)) OR (((status)::text <> 'PUBLISHED'::text) AND (publish_time IS NULL)))),
    CONSTRAINT ck_sys_inbox_message_status CHECK (((status)::text = ANY ((ARRAY['DRAFT'::character varying, 'PENDING'::character varying, 'PUBLISHING'::character varying, 'PUBLISHED'::character varying, 'FAILED'::character varying])::text[])))
);


--
-- Name: TABLE t_sys_inbox_message; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON TABLE public.t_sys_inbox_message IS '站内消息主体';


--
-- Name: COLUMN t_sys_inbox_message.id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_inbox_message.id IS 'ID';


--
-- Name: COLUMN t_sys_inbox_message.scene_key; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_inbox_message.scene_key IS '消息场景键';


--
-- Name: COLUMN t_sys_inbox_message.idempotency_key; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_inbox_message.idempotency_key IS '场景幂等键';


--
-- Name: COLUMN t_sys_inbox_message.title; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_inbox_message.title IS '标题';


--
-- Name: COLUMN t_sys_inbox_message.content; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_inbox_message.content IS '纯文本正文';


--
-- Name: COLUMN t_sys_inbox_message.level; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_inbox_message.level IS '消息级别';


--
-- Name: COLUMN t_sys_inbox_message.status; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_inbox_message.status IS '发布状态';


--
-- Name: COLUMN t_sys_inbox_message.sender_user_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_inbox_message.sender_user_id IS '发布人ID';


--
-- Name: COLUMN t_sys_inbox_message.sender_name; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_inbox_message.sender_name IS '发布人名称快照';
COMMENT ON COLUMN public.t_sys_inbox_message.drafter_name IS '全站公告拟稿人名称快照';


--
-- Name: COLUMN t_sys_inbox_message.audience_type; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_inbox_message.audience_type IS '收件范围类型';


--
-- Name: COLUMN t_sys_inbox_message.recipient_count; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_inbox_message.recipient_count IS '收件人数';


--
-- Name: COLUMN t_sys_inbox_message.publish_time; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_inbox_message.publish_time IS '发布时间';


--
-- Name: COLUMN t_sys_inbox_message.expire_time; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_inbox_message.expire_time IS '失效时间';


--
-- Name: COLUMN t_sys_inbox_message.resource_type; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_inbox_message.resource_type IS '关联业务资源类型';


--
-- Name: COLUMN t_sys_inbox_message.resource_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_inbox_message.resource_id IS '关联业务资源ID';


--
-- Name: COLUMN t_sys_inbox_message.action_code; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_inbox_message.action_code IS '关联业务动作编码';


--
-- Name: COLUMN t_sys_inbox_message.action_payload; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_inbox_message.action_payload IS '关联业务动作参数';


--
-- Name: COLUMN t_sys_inbox_message.attempt_count; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_inbox_message.attempt_count IS '发布尝试次数';


--
-- Name: COLUMN t_sys_inbox_message.claimed_time; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_inbox_message.claimed_time IS '任务领取时间';


--
-- Name: COLUMN t_sys_inbox_message.error_message; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_inbox_message.error_message IS '失败原因';


--
-- Name: COLUMN t_sys_inbox_message.create_time; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_inbox_message.create_time IS '创建时间';


--
-- Name: COLUMN t_sys_inbox_message.update_time; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_inbox_message.update_time IS '更新时间';


--
-- Name: COLUMN t_sys_inbox_message.create_user; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_inbox_message.create_user IS '创建人';


--
-- Name: COLUMN t_sys_inbox_message.update_user; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_inbox_message.update_user IS '修改人';


--
-- Name: COLUMN t_sys_inbox_message.version; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_inbox_message.version IS '乐观锁版本号';


--
-- Name: t_sys_inbox_recipient; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.t_sys_inbox_recipient (
    message_id bigint NOT NULL,
    user_id bigint NOT NULL,
    received_time timestamp without time zone NOT NULL,
    audience_type character varying(30) NOT NULL,
    expire_time timestamp without time zone NOT NULL,
    read_status boolean DEFAULT false NOT NULL,
    read_time timestamp without time zone,
    CONSTRAINT ck_sys_inbox_recipient_audience CHECK (audience_type IN ('ALL_ENABLED_USERS','USERS')),
    CONSTRAINT ck_sys_inbox_recipient_read CHECK ((((read_status = false) AND (read_time IS NULL)) OR ((read_status = true) AND (read_time IS NOT NULL))))
)
PARTITION BY RANGE (received_time);


--
-- Name: TABLE t_sys_inbox_recipient; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON TABLE public.t_sys_inbox_recipient IS '站内消息用户收件状态（月度分区父表）';
COMMENT ON COLUMN public.t_sys_inbox_recipient.audience_type IS '发布时的收件范围快照，供按类未读查询使用';
COMMENT ON COLUMN public.t_sys_inbox_recipient.expire_time IS '发布时的失效时间快照，发布后不可修改';


--
-- Name: COLUMN t_sys_inbox_recipient.message_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_inbox_recipient.message_id IS '消息ID';


--
-- Name: COLUMN t_sys_inbox_recipient.user_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_inbox_recipient.user_id IS '收件用户ID';


--
-- Name: COLUMN t_sys_inbox_recipient.received_time; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_inbox_recipient.received_time IS '收件时间';


--
-- Name: COLUMN t_sys_inbox_recipient.read_status; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_inbox_recipient.read_status IS '是否已读';


--
-- Name: COLUMN t_sys_inbox_recipient.read_time; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_inbox_recipient.read_time IS '阅读时间';


--
-- Name: t_sys_inbox_recipient_default; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.t_sys_inbox_recipient_default (
    message_id bigint NOT NULL,
    user_id bigint NOT NULL,
    received_time timestamp without time zone NOT NULL,
    audience_type character varying(30) NOT NULL,
    expire_time timestamp without time zone NOT NULL,
    read_status boolean DEFAULT false NOT NULL,
    read_time timestamp without time zone,
    CONSTRAINT ck_sys_inbox_recipient_audience CHECK (audience_type IN ('ALL_ENABLED_USERS','USERS')),
    CONSTRAINT ck_sys_inbox_recipient_read CHECK ((((read_status = false) AND (read_time IS NULL)) OR ((read_status = true) AND (read_time IS NOT NULL))))
);


--
-- Name: t_sys_job; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.t_sys_job (
    id bigint NOT NULL,
    job_name character varying(200) NOT NULL,
    description character varying(500),
    job_class_name character varying(500) NOT NULL,
    cron_expression character varying(100) NOT NULL,
    job_data text,
    status character varying(20) DEFAULT 'ENABLED'::character varying NOT NULL,
    create_time timestamp without time zone,
    update_time timestamp without time zone,
    create_user bigint,
    update_user bigint,
    number character varying(100) NOT NULL,
    is_system boolean DEFAULT false,
    version integer DEFAULT 0 NOT NULL,
    mutex_key character varying(100),
    app_id bigint NOT NULL
);


--
-- Name: TABLE t_sys_job; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON TABLE public.t_sys_job IS '定时任务';


--
-- Name: COLUMN t_sys_job.id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_job.id IS 'ID';


--
-- Name: COLUMN t_sys_job.job_name; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_job.job_name IS '任务名称';




--
-- Name: COLUMN t_sys_job.description; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_job.description IS '描述';


--
-- Name: COLUMN t_sys_job.job_class_name; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_job.job_class_name IS '执行类名';


--
-- Name: COLUMN t_sys_job.cron_expression; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_job.cron_expression IS 'Cron表达式';


--
-- Name: COLUMN t_sys_job.job_data; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_job.job_data IS '任务参数';


--
-- Name: COLUMN t_sys_job.status; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_job.status IS '状态';


--
-- Name: COLUMN t_sys_job.create_time; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_job.create_time IS '创建时间';


--
-- Name: COLUMN t_sys_job.update_time; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_job.update_time IS '更新时间';


--
-- Name: COLUMN t_sys_job.create_user; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_job.create_user IS '创建人';


--
-- Name: COLUMN t_sys_job.update_user; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_job.update_user IS '修改人';


--
-- Name: COLUMN t_sys_job.number; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_job.number IS '编码';


--
-- Name: COLUMN t_sys_job.is_system; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_job.is_system IS '是否系统内置';


--
-- Name: COLUMN t_sys_job.version; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_job.version IS '乐观锁版本号';


--
-- Name: COLUMN t_sys_job.mutex_key; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_job.mutex_key IS '共享资源互斥键；不同任务使用相同键时，同一时刻只执行一个';


--
-- Name: t_sys_job_log; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.t_sys_job_log (
    id bigint NOT NULL,
    job_id bigint,
    job_name character varying(200),
    start_time timestamp without time zone NOT NULL,
    end_time timestamp without time zone,
    duration_ms bigint,
    status character varying(20),
    error_message text,
    trace_id character varying(64),
    instance_id character varying(200),
    fire_instance_id character varying(200),
    create_time timestamp without time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    domain_id bigint NOT NULL,
    domain_name varchar(255) NOT NULL,
    app_id bigint NOT NULL,
    app_name varchar(255) NOT NULL
)
PARTITION BY RANGE (start_time);


--
-- Name: TABLE t_sys_job_log; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON TABLE public.t_sys_job_log IS '定时任务执行实例（在线分区父表）';


--
-- Name: COLUMN t_sys_job_log.id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_job_log.id IS 'ID';


--
-- Name: COLUMN t_sys_job_log.job_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_job_log.job_id IS '任务ID';


--
-- Name: COLUMN t_sys_job_log.job_name; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_job_log.job_name IS '任务名称';




--
-- Name: COLUMN t_sys_job_log.start_time; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_job_log.start_time IS '开始时间';


--
-- Name: COLUMN t_sys_job_log.end_time; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_job_log.end_time IS '结束时间';


--
-- Name: COLUMN t_sys_job_log.duration_ms; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_job_log.duration_ms IS '耗时(ms)';


--
-- Name: COLUMN t_sys_job_log.status; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_job_log.status IS '状态';


--
-- Name: COLUMN t_sys_job_log.error_message; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_job_log.error_message IS '错误信息';


--
-- Name: COLUMN t_sys_job_log.trace_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_job_log.trace_id IS '链路追踪ID';


--
-- Name: COLUMN t_sys_job_log.instance_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_job_log.instance_id IS '实际执行应用实例（Quartz instanceId）';


--
-- Name: COLUMN t_sys_job_log.fire_instance_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_job_log.fire_instance_id IS 'Quartz本次触发实例ID';


--
-- Name: COLUMN t_sys_job_log.create_time; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_job_log.create_time IS '创建时间';


--
-- Name: t_sys_job_log_default; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.t_sys_job_log_default (
    id bigint NOT NULL,
    job_id bigint,
    job_name character varying(200),
    start_time timestamp without time zone NOT NULL,
    end_time timestamp without time zone,
    duration_ms bigint,
    status character varying(20),
    error_message text,
    trace_id character varying(64),
    instance_id character varying(200),
    fire_instance_id character varying(200),
    create_time timestamp without time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    domain_id bigint NOT NULL,
    domain_name varchar(255) NOT NULL,
    app_id bigint NOT NULL,
    app_name varchar(255) NOT NULL
);


--
-- Name: t_sys_job_log_history; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.t_sys_job_log_history (
    id bigint NOT NULL,
    job_id bigint,
    job_name character varying(200),
    start_time timestamp without time zone NOT NULL,
    end_time timestamp without time zone,
    duration_ms bigint,
    status character varying(20),
    error_message text,
    trace_id character varying(64),
    instance_id character varying(200),
    fire_instance_id character varying(200),
    create_time timestamp without time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    domain_id bigint NOT NULL,
    domain_name varchar(255) NOT NULL,
    app_id bigint NOT NULL,
    app_name varchar(255) NOT NULL
)
PARTITION BY RANGE (start_time);


--
-- Name: TABLE t_sys_job_log_history; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON TABLE public.t_sys_job_log_history IS '定时任务执行实例（历史分区父表）';


--
-- Name: COLUMN t_sys_job_log_history.id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_job_log_history.id IS 'ID';


--
-- Name: COLUMN t_sys_job_log_history.job_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_job_log_history.job_id IS '任务ID';


--
-- Name: COLUMN t_sys_job_log_history.job_name; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_job_log_history.job_name IS '任务名称';




--
-- Name: COLUMN t_sys_job_log_history.start_time; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_job_log_history.start_time IS '开始时间';


--
-- Name: COLUMN t_sys_job_log_history.end_time; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_job_log_history.end_time IS '结束时间';


--
-- Name: COLUMN t_sys_job_log_history.duration_ms; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_job_log_history.duration_ms IS '耗时(ms)';


--
-- Name: COLUMN t_sys_job_log_history.status; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_job_log_history.status IS '状态';


--
-- Name: COLUMN t_sys_job_log_history.error_message; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_job_log_history.error_message IS '错误信息';


--
-- Name: COLUMN t_sys_job_log_history.trace_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_job_log_history.trace_id IS '链路追踪ID';


--
-- Name: COLUMN t_sys_job_log_history.instance_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_job_log_history.instance_id IS '实际执行应用实例（Quartz instanceId）';


--
-- Name: COLUMN t_sys_job_log_history.fire_instance_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_job_log_history.fire_instance_id IS 'Quartz本次触发实例ID';


--
-- Name: COLUMN t_sys_job_log_history.create_time; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_job_log_history.create_time IS '创建时间';


--
-- Name: t_sys_login_log; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.t_sys_login_log (
    id bigint NOT NULL,
    user_id bigint,
    username character varying(255),
    nickname character varying(255),
    event_type character varying(32) NOT NULL,
    success boolean DEFAULT true NOT NULL,
    fail_reason character varying(512),
    ip character varying(64),
    user_agent character varying(1024),
    trace_id character varying(64),
    create_time timestamp without time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    update_time timestamp without time zone,
    create_user bigint,
    update_user bigint,
    issuer_user_id bigint,
    grant_id character varying(64),
    grant_reason character varying(500),
    grant_expires_at timestamp without time zone
)
PARTITION BY RANGE (create_time);


--
-- Name: TABLE t_sys_login_log; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON TABLE public.t_sys_login_log IS '系统服务-登录登出日志（在线分区父表）';


--
-- Name: COLUMN t_sys_login_log.id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_login_log.id IS 'ID';


--
-- Name: COLUMN t_sys_login_log.user_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_login_log.user_id IS '用户ID';


--
-- Name: COLUMN t_sys_login_log.username; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_login_log.username IS '登录标识（用户名或邮箱）';


--
-- Name: COLUMN t_sys_login_log.nickname; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_login_log.nickname IS '昵称';


--
-- Name: COLUMN t_sys_login_log.event_type; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_login_log.event_type IS '事件类型';


--
-- Name: COLUMN t_sys_login_log.success; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_login_log.success IS '是否成功';


--
-- Name: COLUMN t_sys_login_log.fail_reason; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_login_log.fail_reason IS '失败原因';


--
-- Name: COLUMN t_sys_login_log.ip; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_login_log.ip IS 'IP地址';


--
-- Name: COLUMN t_sys_login_log.user_agent; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_login_log.user_agent IS 'User-Agent';


--
-- Name: COLUMN t_sys_login_log.trace_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_login_log.trace_id IS '链路追踪ID';


--
-- Name: COLUMN t_sys_login_log.create_time; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_login_log.create_time IS '创建时间';


--
-- Name: COLUMN t_sys_login_log.update_time; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_login_log.update_time IS '更新时间';


--
-- Name: COLUMN t_sys_login_log.create_user; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_login_log.create_user IS '创建人';


--
-- Name: COLUMN t_sys_login_log.update_user; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_login_log.update_user IS '修改人';


--
-- Name: COLUMN t_sys_login_log.issuer_user_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_login_log.issuer_user_id IS '代登录凭证签发管理员ID';


--
-- Name: COLUMN t_sys_login_log.grant_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_login_log.grant_id IS '代登录授权编号';


--
-- Name: COLUMN t_sys_login_log.grant_reason; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_login_log.grant_reason IS '代登录原因';


--
-- Name: COLUMN t_sys_login_log.grant_expires_at; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_login_log.grant_expires_at IS '代登录凭证计划失效时间';


--
-- Name: t_sys_login_log_default; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.t_sys_login_log_default (
    id bigint NOT NULL,
    user_id bigint,
    username character varying(255),
    nickname character varying(255),
    event_type character varying(32) NOT NULL,
    success boolean DEFAULT true NOT NULL,
    fail_reason character varying(512),
    ip character varying(64),
    user_agent character varying(1024),
    trace_id character varying(64),
    create_time timestamp without time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    update_time timestamp without time zone,
    create_user bigint,
    update_user bigint,
    issuer_user_id bigint,
    grant_id character varying(64),
    grant_reason character varying(500),
    grant_expires_at timestamp without time zone
);


--
-- Name: t_sys_login_log_history; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.t_sys_login_log_history (
    id bigint NOT NULL,
    user_id bigint,
    username character varying(255),
    nickname character varying(255),
    event_type character varying(32) NOT NULL,
    success boolean DEFAULT true NOT NULL,
    fail_reason character varying(512),
    ip character varying(64),
    user_agent character varying(1024),
    trace_id character varying(64),
    create_time timestamp without time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    update_time timestamp without time zone,
    create_user bigint,
    update_user bigint,
    issuer_user_id bigint,
    grant_id character varying(64),
    grant_reason character varying(500),
    grant_expires_at timestamp without time zone
)
PARTITION BY RANGE (create_time);


--
-- Name: TABLE t_sys_login_log_history; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON TABLE public.t_sys_login_log_history IS '系统服务-登录登出日志（历史分区父表）';


--
-- Name: COLUMN t_sys_login_log_history.id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_login_log_history.id IS 'ID';


--
-- Name: COLUMN t_sys_login_log_history.user_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_login_log_history.user_id IS '用户ID';


--
-- Name: COLUMN t_sys_login_log_history.username; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_login_log_history.username IS '登录标识（用户名或邮箱）';


--
-- Name: COLUMN t_sys_login_log_history.nickname; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_login_log_history.nickname IS '昵称';


--
-- Name: COLUMN t_sys_login_log_history.event_type; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_login_log_history.event_type IS '事件类型';


--
-- Name: COLUMN t_sys_login_log_history.success; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_login_log_history.success IS '是否成功';


--
-- Name: COLUMN t_sys_login_log_history.fail_reason; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_login_log_history.fail_reason IS '失败原因';


--
-- Name: COLUMN t_sys_login_log_history.ip; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_login_log_history.ip IS 'IP地址';


--
-- Name: COLUMN t_sys_login_log_history.user_agent; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_login_log_history.user_agent IS 'User-Agent';


--
-- Name: COLUMN t_sys_login_log_history.trace_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_login_log_history.trace_id IS '链路追踪ID';


--
-- Name: COLUMN t_sys_login_log_history.create_time; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_login_log_history.create_time IS '创建时间';


--
-- Name: COLUMN t_sys_login_log_history.update_time; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_login_log_history.update_time IS '更新时间';


--
-- Name: COLUMN t_sys_login_log_history.create_user; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_login_log_history.create_user IS '创建人';


--
-- Name: COLUMN t_sys_login_log_history.update_user; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_login_log_history.update_user IS '修改人';


--
-- Name: COLUMN t_sys_login_log_history.issuer_user_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_login_log_history.issuer_user_id IS '代登录凭证签发管理员ID';


--
-- Name: COLUMN t_sys_login_log_history.grant_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_login_log_history.grant_id IS '代登录授权编号';


--
-- Name: COLUMN t_sys_login_log_history.grant_reason; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_login_log_history.grant_reason IS '代登录原因';


--
-- Name: COLUMN t_sys_login_log_history.grant_expires_at; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_login_log_history.grant_expires_at IS '代登录凭证计划失效时间';


--
-- Name: t_sys_menu; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.t_sys_menu (
    id bigint NOT NULL,
    number character varying(255),
    name character varying(255) NOT NULL,
    level integer NOT NULL,
    parent_id bigint DEFAULT 0 NOT NULL,
    app_id bigint NOT NULL,
    permission_id bigint NOT NULL,
    path character varying(512),
    component character varying(512),
    icon character varying(255),
    description character varying(512),
    sort integer DEFAULT 99,
    enabled boolean DEFAULT true NOT NULL,
    create_time timestamp without time zone DEFAULT now(),
    update_time timestamp without time zone DEFAULT now(),
    create_user bigint,
    update_user bigint,
    version integer DEFAULT 0 NOT NULL,
    feature_id bigint,
    target_type character varying(20),
    external_url character varying(2048),
    external_open_mode character varying(20),
    CONSTRAINT ck_sys_menu_page_feature CHECK (((level <> 1) OR (feature_id IS NOT NULL))),
    CONSTRAINT ck_sys_menu_page_target CHECK ((((level = 0) AND (target_type IS NULL) AND (path IS NULL) AND (component IS NULL) AND (external_url IS NULL) AND (external_open_mode IS NULL)) OR ((level = 1) AND ((target_type)::text = 'INTERNAL_PAGE'::text) AND (NULLIF(btrim((path)::text), ''::text) IS NOT NULL) AND (NULLIF(btrim((component)::text), ''::text) IS NOT NULL) AND (external_url IS NULL) AND (external_open_mode IS NULL)) OR ((level = 1) AND ((target_type)::text = 'EXTERNAL_LINK'::text) AND (path IS NULL) AND (component IS NULL) AND (NULLIF(btrim((external_url)::text), ''::text) IS NOT NULL) AND ((external_open_mode)::text = ANY ((ARRAY['NEW_TAB'::character varying, 'IFRAME'::character varying])::text[])))))
);


--
-- Name: TABLE t_sys_menu; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON TABLE public.t_sys_menu IS '菜单';


--
-- Name: COLUMN t_sys_menu.id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_menu.id IS 'ID';


--
-- Name: COLUMN t_sys_menu.number; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_menu.number IS '编码';


--
-- Name: COLUMN t_sys_menu.name; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_menu.name IS '名称';


--
-- Name: COLUMN t_sys_menu.level; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_menu.level IS '级别';


--
-- Name: COLUMN t_sys_menu.parent_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_menu.parent_id IS '父级ID';


--
-- Name: COLUMN t_sys_menu.app_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_menu.app_id IS '所属应用ID';


--
-- Name: COLUMN t_sys_menu.permission_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_menu.permission_id IS '权限ID';


--
-- Name: COLUMN t_sys_menu.path; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_menu.path IS '路径';


--
-- Name: COLUMN t_sys_menu.component; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_menu.component IS '组件';


--
-- Name: COLUMN t_sys_menu.icon; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_menu.icon IS '图标';


--
-- Name: COLUMN t_sys_menu.description; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_menu.description IS '描述';


--
-- Name: COLUMN t_sys_menu.sort; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_menu.sort IS '排序';


--
-- Name: COLUMN t_sys_menu.enabled; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_menu.enabled IS '启用状态';


--
-- Name: COLUMN t_sys_menu.create_time; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_menu.create_time IS '创建时间';


--
-- Name: COLUMN t_sys_menu.update_time; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_menu.update_time IS '更新时间';


--
-- Name: COLUMN t_sys_menu.create_user; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_menu.create_user IS '创建人';


--
-- Name: COLUMN t_sys_menu.update_user; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_menu.update_user IS '修改人';


--
-- Name: COLUMN t_sys_menu.version; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_menu.version IS '乐观锁版本';


--
-- Name: COLUMN t_sys_menu.feature_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_menu.feature_id IS '所属功能ID';


--
-- Name: COLUMN t_sys_menu.target_type; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_menu.target_type IS '页面目标类型：INTERNAL_PAGE、EXTERNAL_LINK';


--
-- Name: COLUMN t_sys_menu.external_url; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_menu.external_url IS '外部链接地址';


--
-- Name: COLUMN t_sys_menu.external_open_mode; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_menu.external_open_mode IS '外链打开方式：NEW_TAB、IFRAME';


-- 每个规则与对象只保留一个采样时间，事件结束或尚未出现异常时也能排除迟到的结果。
CREATE TABLE public.t_sys_monitor_alert_observation (
    rule_id bigint NOT NULL,
    scope_id character varying(100) NOT NULL,
    sampled_at timestamp without time zone NOT NULL,
    PRIMARY KEY (rule_id, scope_id)
);

COMMENT ON TABLE public.t_sys_monitor_alert_observation IS '监控告警最近处理的采样';
COMMENT ON COLUMN public.t_sys_monitor_alert_observation.rule_id IS '告警规则 ID';
COMMENT ON COLUMN public.t_sys_monitor_alert_observation.scope_id IS '规则作用对象标识';
COMMENT ON COLUMN public.t_sys_monitor_alert_observation.sampled_at IS '最近处理的采样时间';


--
-- Name: t_sys_monitor_alert_incident; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.t_sys_monitor_alert_incident (
    id bigint NOT NULL,
    rule_id bigint NOT NULL,
    rule_code character varying(80) NOT NULL,
    scope_type character varying(20) NOT NULL,
    scope_id character varying(100) NOT NULL,
    status character varying(20) NOT NULL,
    cycle_key character varying(80) NOT NULL,
    started_at timestamp without time zone NOT NULL,
    fired_at timestamp without time zone,
    recovered_at timestamp without time zone,
    last_evaluated_at timestamp without time zone NOT NULL,
    last_value numeric(20,6),
    peak_value numeric(20,6),
    threshold numeric(20,6) NOT NULL,
    last_notified_at timestamp without time zone,
    notification_count integer DEFAULT 0 NOT NULL,
    summary character varying(500) NOT NULL,
    version integer DEFAULT 0 NOT NULL,
    close_reason character varying(30),
    CONSTRAINT ck_monitor_alert_incident_close_reason CHECK (((((status)::text = 'CLOSED'::text) AND ((close_reason)::text = ANY ((ARRAY['PENDING_CLEARED'::character varying, 'INSTANCE_RETIRED'::character varying, 'RULE_DISABLED'::character varying, 'METRIC_UNAVAILABLE'::character varying])::text[]))) OR (((status)::text <> 'CLOSED'::text) AND (close_reason IS NULL)))),
    CONSTRAINT ck_monitor_alert_incident_status CHECK (((status)::text = ANY ((ARRAY['PENDING'::character varying, 'FIRING'::character varying, 'RECOVERED'::character varying, 'CLOSED'::character varying])::text[])))
);


--
-- Name: TABLE t_sys_monitor_alert_incident; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON TABLE public.t_sys_monitor_alert_incident IS '监控告警事件';


--
-- Name: COLUMN t_sys_monitor_alert_incident.id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_monitor_alert_incident.id IS 'ID';


--
-- Name: COLUMN t_sys_monitor_alert_incident.rule_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_monitor_alert_incident.rule_id IS '告警规则ID';


--
-- Name: COLUMN t_sys_monitor_alert_incident.rule_code; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_monitor_alert_incident.rule_code IS '规则编码';


--
-- Name: COLUMN t_sys_monitor_alert_incident.scope_type; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_monitor_alert_incident.scope_type IS '作用对象类型';


--
-- Name: COLUMN t_sys_monitor_alert_incident.scope_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_monitor_alert_incident.scope_id IS '作用对象标识';


--
-- Name: COLUMN t_sys_monitor_alert_incident.status; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_monitor_alert_incident.status IS '告警状态';


--
-- Name: COLUMN t_sys_monitor_alert_incident.cycle_key; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_monitor_alert_incident.cycle_key IS '告警周期幂等键';


--
-- Name: COLUMN t_sys_monitor_alert_incident.started_at; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_monitor_alert_incident.started_at IS '异常开始时间';


--
-- Name: COLUMN t_sys_monitor_alert_incident.fired_at; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_monitor_alert_incident.fired_at IS '触发时间';


--
-- Name: COLUMN t_sys_monitor_alert_incident.recovered_at; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_monitor_alert_incident.recovered_at IS '恢复时间';


--
-- Name: COLUMN t_sys_monitor_alert_incident.last_evaluated_at; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_monitor_alert_incident.last_evaluated_at IS '最后评估时间';


--
-- Name: COLUMN t_sys_monitor_alert_incident.last_value; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_monitor_alert_incident.last_value IS '最新值';


--
-- Name: COLUMN t_sys_monitor_alert_incident.peak_value; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_monitor_alert_incident.peak_value IS '峰值';


--
-- Name: COLUMN t_sys_monitor_alert_incident.threshold; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_monitor_alert_incident.threshold IS '触发阈值快照';


--
-- Name: COLUMN t_sys_monitor_alert_incident.last_notified_at; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_monitor_alert_incident.last_notified_at IS '最后通知时间';


--
-- Name: COLUMN t_sys_monitor_alert_incident.notification_count; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_monitor_alert_incident.notification_count IS '通知次数';


--
-- Name: COLUMN t_sys_monitor_alert_incident.summary; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_monitor_alert_incident.summary IS '摘要';


--
-- Name: COLUMN t_sys_monitor_alert_incident.version; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_monitor_alert_incident.version IS '乐观锁版本号';


--
-- Name: COLUMN t_sys_monitor_alert_incident.close_reason; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_monitor_alert_incident.close_reason IS '非恢复性关闭原因：条件清除、实例退役、规则停用或指标不可用';


--
-- Name: t_sys_monitor_alert_notification; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.t_sys_monitor_alert_notification (
    id bigint NOT NULL,
    incident_id bigint NOT NULL,
    notification_type character varying(20) NOT NULL,
    sequence_no integer NOT NULL,
    status character varying(20) NOT NULL,
    attempt_count integer DEFAULT 0 NOT NULL,
    next_attempt_time timestamp without time zone NOT NULL,
    claimed_time timestamp without time zone,
    email_task_id bigint,
    error_message character varying(500),
    create_time timestamp without time zone NOT NULL,
    completed_time timestamp without time zone,
    CONSTRAINT ck_monitor_alert_notification_status CHECK (((status)::text = ANY ((ARRAY['PENDING'::character varying, 'PROCESSING'::character varying, 'SUCCESS'::character varying, 'RETRY'::character varying, 'FAILED'::character varying, 'SKIPPED'::character varying])::text[])))
);


--
-- Name: TABLE t_sys_monitor_alert_notification; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON TABLE public.t_sys_monitor_alert_notification IS '监控告警邮件通知发件箱';


--
-- Name: COLUMN t_sys_monitor_alert_notification.id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_monitor_alert_notification.id IS 'ID';


--
-- Name: COLUMN t_sys_monitor_alert_notification.incident_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_monitor_alert_notification.incident_id IS '告警事件ID';


--
-- Name: COLUMN t_sys_monitor_alert_notification.notification_type; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_monitor_alert_notification.notification_type IS '通知类型';


--
-- Name: COLUMN t_sys_monitor_alert_notification.sequence_no; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_monitor_alert_notification.sequence_no IS '同类型通知序号';


--
-- Name: COLUMN t_sys_monitor_alert_notification.status; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_monitor_alert_notification.status IS '投递状态';


--
-- Name: COLUMN t_sys_monitor_alert_notification.attempt_count; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_monitor_alert_notification.attempt_count IS '尝试次数';


--
-- Name: COLUMN t_sys_monitor_alert_notification.next_attempt_time; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_monitor_alert_notification.next_attempt_time IS '下次尝试时间';


--
-- Name: COLUMN t_sys_monitor_alert_notification.claimed_time; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_monitor_alert_notification.claimed_time IS '领取时间';


--
-- Name: COLUMN t_sys_monitor_alert_notification.email_task_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_monitor_alert_notification.email_task_id IS '邮件任务ID';


--
-- Name: COLUMN t_sys_monitor_alert_notification.error_message; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_monitor_alert_notification.error_message IS '错误信息';


--
-- Name: COLUMN t_sys_monitor_alert_notification.create_time; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_monitor_alert_notification.create_time IS '创建时间';


--
-- Name: COLUMN t_sys_monitor_alert_notification.completed_time; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_monitor_alert_notification.completed_time IS '完成时间';


--
-- Name: t_sys_monitor_alert_rule; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.t_sys_monitor_alert_rule (
    id bigint NOT NULL,
    rule_code character varying(80) NOT NULL,
    name character varying(200) NOT NULL,
    scope_type character varying(20) NOT NULL,
    enabled boolean NOT NULL,
    severity character varying(20) NOT NULL,
    threshold numeric(20,6) NOT NULL,
    duration_seconds integer NOT NULL,
    recovery_threshold numeric(20,6),
    repeat_interval_seconds integer NOT NULL,
    email_enabled boolean NOT NULL,
    description character varying(500),
    version integer DEFAULT 0 NOT NULL,
    create_time timestamp without time zone NOT NULL,
    update_time timestamp without time zone NOT NULL,
    create_user bigint,
    update_user bigint,
    value_kind character varying(20) NOT NULL,
    display_unit character varying(20) NOT NULL,
    min_value numeric(20,6) NOT NULL,
    max_value numeric(20,6),
    recommended_threshold numeric(20,6) NOT NULL,
    CONSTRAINT ck_monitor_alert_rule_range CHECK (((threshold >= min_value) AND ((max_value IS NULL) OR (threshold <= max_value)) AND ((recovery_threshold IS NULL) OR ((recovery_threshold >= min_value) AND ((max_value IS NULL) OR (recovery_threshold <= max_value)))))),
    CONSTRAINT ck_monitor_alert_rule_scope CHECK (((scope_type)::text = ANY ((ARRAY['HOST'::character varying, 'INSTANCE'::character varying, 'DATABASE'::character varying])::text[]))),
    CONSTRAINT ck_monitor_alert_rule_severity CHECK (((severity)::text = ANY ((ARRAY['INFO'::character varying, 'WARNING'::character varying, 'CRITICAL'::character varying])::text[]))),
    CONSTRAINT ck_monitor_alert_rule_value_kind CHECK (((value_kind)::text = ANY ((ARRAY['RATIO'::character varying, 'COUNT'::character varying, 'BOOLEAN'::character varying, 'RATE'::character varying, 'DURATION_MS'::character varying])::text[])))
);


--
-- Name: TABLE t_sys_monitor_alert_rule; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON TABLE public.t_sys_monitor_alert_rule IS '监控告警规则';


--
-- Name: COLUMN t_sys_monitor_alert_rule.id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_monitor_alert_rule.id IS 'ID';


--
-- Name: COLUMN t_sys_monitor_alert_rule.rule_code; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_monitor_alert_rule.rule_code IS '预定义规则编码';


--
-- Name: COLUMN t_sys_monitor_alert_rule.name; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_monitor_alert_rule.name IS '名称';


--
-- Name: COLUMN t_sys_monitor_alert_rule.scope_type; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_monitor_alert_rule.scope_type IS '作用对象类型';


--
-- Name: COLUMN t_sys_monitor_alert_rule.enabled; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_monitor_alert_rule.enabled IS '启用状态';


--
-- Name: COLUMN t_sys_monitor_alert_rule.severity; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_monitor_alert_rule.severity IS '严重程度';


--
-- Name: COLUMN t_sys_monitor_alert_rule.threshold; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_monitor_alert_rule.threshold IS '触发阈值';


--
-- Name: COLUMN t_sys_monitor_alert_rule.duration_seconds; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_monitor_alert_rule.duration_seconds IS '持续时间秒数';


--
-- Name: COLUMN t_sys_monitor_alert_rule.recovery_threshold; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_monitor_alert_rule.recovery_threshold IS '恢复阈值';


--
-- Name: COLUMN t_sys_monitor_alert_rule.repeat_interval_seconds; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_monitor_alert_rule.repeat_interval_seconds IS '重复通知间隔秒数';


--
-- Name: COLUMN t_sys_monitor_alert_rule.email_enabled; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_monitor_alert_rule.email_enabled IS '是否发送邮件';


--
-- Name: COLUMN t_sys_monitor_alert_rule.description; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_monitor_alert_rule.description IS '描述';


--
-- Name: COLUMN t_sys_monitor_alert_rule.version; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_monitor_alert_rule.version IS '乐观锁版本号';


--
-- Name: COLUMN t_sys_monitor_alert_rule.create_time; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_monitor_alert_rule.create_time IS '创建时间';


--
-- Name: COLUMN t_sys_monitor_alert_rule.update_time; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_monitor_alert_rule.update_time IS '更新时间';


--
-- Name: COLUMN t_sys_monitor_alert_rule.create_user; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_monitor_alert_rule.create_user IS '创建人用户ID';


--
-- Name: COLUMN t_sys_monitor_alert_rule.update_user; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_monitor_alert_rule.update_user IS '更新人用户ID';


--
-- Name: COLUMN t_sys_monitor_alert_rule.value_kind; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_monitor_alert_rule.value_kind IS '值类型：RATIO/COUNT/BOOLEAN/RATE/DURATION_MS';


--
-- Name: COLUMN t_sys_monitor_alert_rule.display_unit; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_monitor_alert_rule.display_unit IS '展示单位';


--
-- Name: COLUMN t_sys_monitor_alert_rule.min_value; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_monitor_alert_rule.min_value IS '最小可配置值';


--
-- Name: COLUMN t_sys_monitor_alert_rule.max_value; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_monitor_alert_rule.max_value IS '最大可配置值';


--
-- Name: COLUMN t_sys_monitor_alert_rule.recommended_threshold; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_monitor_alert_rule.recommended_threshold IS '推荐触发阈值';


--
-- Name: t_sys_monitor_alert_rule_recipient; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.t_sys_monitor_alert_rule_recipient (
    id bigint NOT NULL,
    rule_id bigint NOT NULL,
    user_id bigint NOT NULL,
    create_time timestamp without time zone NOT NULL
);


--
-- Name: TABLE t_sys_monitor_alert_rule_recipient; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON TABLE public.t_sys_monitor_alert_rule_recipient IS '监控告警邮件接收人';


--
-- Name: COLUMN t_sys_monitor_alert_rule_recipient.id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_monitor_alert_rule_recipient.id IS 'ID';


--
-- Name: COLUMN t_sys_monitor_alert_rule_recipient.rule_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_monitor_alert_rule_recipient.rule_id IS '告警规则ID';


--
-- Name: COLUMN t_sys_monitor_alert_rule_recipient.user_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_monitor_alert_rule_recipient.user_id IS '接收用户ID';


--
-- Name: COLUMN t_sys_monitor_alert_rule_recipient.create_time; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_monitor_alert_rule_recipient.create_time IS '创建时间';


--
-- Name: t_sys_monitor_host; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.t_sys_monitor_host (
    id bigint NOT NULL,
    host_id character varying(100) NOT NULL,
    host_name character varying(200) NOT NULL,
    os_name character varying(100),
    os_version character varying(200),
    arch character varying(50),
    first_seen_time timestamp without time zone NOT NULL,
    last_seen_time timestamp without time zone NOT NULL
);


--
-- Name: TABLE t_sys_monitor_host; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON TABLE public.t_sys_monitor_host IS '监控主机目录';


--
-- Name: COLUMN t_sys_monitor_host.id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_monitor_host.id IS 'ID';


--
-- Name: COLUMN t_sys_monitor_host.host_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_monitor_host.host_id IS '运行主机稳定标识';


--
-- Name: COLUMN t_sys_monitor_host.host_name; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_monitor_host.host_name IS '主机名称';


--
-- Name: COLUMN t_sys_monitor_host.os_name; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_monitor_host.os_name IS '操作系统名称';


--
-- Name: COLUMN t_sys_monitor_host.os_version; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_monitor_host.os_version IS '操作系统版本';


--
-- Name: COLUMN t_sys_monitor_host.arch; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_monitor_host.arch IS '系统架构';


--
-- Name: COLUMN t_sys_monitor_host.first_seen_time; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_monitor_host.first_seen_time IS '首次发现时间';


--
-- Name: COLUMN t_sys_monitor_host.last_seen_time; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_monitor_host.last_seen_time IS '最后发现时间';


--
-- Name: t_sys_monitor_host_history; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.t_sys_monitor_host_history (
    id bigint NOT NULL,
    host_id character varying(100) NOT NULL,
    sample_bucket timestamp without time zone NOT NULL,
    sample_time timestamp without time zone NOT NULL,
    cpu_usage numeric(8,6),
    load_average numeric(12,4),
    memory_total bigint,
    memory_used bigint,
    swap_total bigint,
    swap_used bigint,
    filesystem_total bigint,
    filesystem_used bigint,
    disk_read_rate numeric(20,2),
    disk_write_rate numeric(20,2),
    network_receive_rate numeric(20,2),
    network_transmit_rate numeric(20,2),
    worst_filesystem_usage numeric(8,6),
    worst_mount character varying(500)
);


--
-- Name: TABLE t_sys_monitor_host_history; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON TABLE public.t_sys_monitor_host_history IS '主机监控历史';


--
-- Name: COLUMN t_sys_monitor_host_history.id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_monitor_host_history.id IS 'ID';


--
-- Name: COLUMN t_sys_monitor_host_history.host_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_monitor_host_history.host_id IS '运行主机稳定标识';


--
-- Name: COLUMN t_sys_monitor_host_history.sample_bucket; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_monitor_host_history.sample_bucket IS '采样时间桶';


--
-- Name: COLUMN t_sys_monitor_host_history.sample_time; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_monitor_host_history.sample_time IS '采样时间';


--
-- Name: COLUMN t_sys_monitor_host_history.cpu_usage; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_monitor_host_history.cpu_usage IS 'CPU 使用率';


--
-- Name: COLUMN t_sys_monitor_host_history.load_average; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_monitor_host_history.load_average IS '系统负载均值';


--
-- Name: COLUMN t_sys_monitor_host_history.memory_total; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_monitor_host_history.memory_total IS '物理内存总字节数';


--
-- Name: COLUMN t_sys_monitor_host_history.memory_used; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_monitor_host_history.memory_used IS '物理内存已用字节数';


--
-- Name: COLUMN t_sys_monitor_host_history.swap_total; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_monitor_host_history.swap_total IS '交换区总字节数';


--
-- Name: COLUMN t_sys_monitor_host_history.swap_used; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_monitor_host_history.swap_used IS '交换区已用字节数';


--
-- Name: COLUMN t_sys_monitor_host_history.filesystem_total; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_monitor_host_history.filesystem_total IS '文件系统总字节数';


--
-- Name: COLUMN t_sys_monitor_host_history.filesystem_used; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_monitor_host_history.filesystem_used IS '文件系统已用字节数';


--
-- Name: COLUMN t_sys_monitor_host_history.disk_read_rate; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_monitor_host_history.disk_read_rate IS '磁盘每秒读取字节数';


--
-- Name: COLUMN t_sys_monitor_host_history.disk_write_rate; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_monitor_host_history.disk_write_rate IS '磁盘每秒写入字节数';


--
-- Name: COLUMN t_sys_monitor_host_history.network_receive_rate; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_monitor_host_history.network_receive_rate IS '网络每秒接收字节数';


--
-- Name: COLUMN t_sys_monitor_host_history.network_transmit_rate; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_monitor_host_history.network_transmit_rate IS '网络每秒发送字节数';


--
-- Name: COLUMN t_sys_monitor_host_history.worst_filesystem_usage; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_monitor_host_history.worst_filesystem_usage IS '最高使用率文件系统使用率';


--
-- Name: COLUMN t_sys_monitor_host_history.worst_mount; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_monitor_host_history.worst_mount IS '最高使用率挂载点';


--
-- Name: t_sys_monitor_instance; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.t_sys_monitor_instance (
    id bigint NOT NULL,
    instance_id character varying(100) NOT NULL,
    host_id character varying(100) NOT NULL,
    application_name character varying(200) NOT NULL,
    application_version character varying(100),
    first_seen_time timestamp without time zone NOT NULL,
    last_seen_time timestamp without time zone NOT NULL,
    last_start_time timestamp without time zone NOT NULL,
    lifecycle character varying(20) DEFAULT 'ACTIVE'::character varying NOT NULL,
    retired_at timestamp without time zone,
    CONSTRAINT ck_monitor_instance_lifecycle CHECK (((lifecycle)::text = ANY ((ARRAY['ACTIVE'::character varying, 'RETIRED'::character varying])::text[])))
);


--
-- Name: TABLE t_sys_monitor_instance; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON TABLE public.t_sys_monitor_instance IS '应用实例监控目录';


--
-- Name: COLUMN t_sys_monitor_instance.id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_monitor_instance.id IS 'ID';


--
-- Name: COLUMN t_sys_monitor_instance.instance_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_monitor_instance.instance_id IS '应用实例稳定标识';


--
-- Name: COLUMN t_sys_monitor_instance.host_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_monitor_instance.host_id IS '运行主机稳定标识';


--
-- Name: COLUMN t_sys_monitor_instance.application_name; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_monitor_instance.application_name IS '应用名称';


--
-- Name: COLUMN t_sys_monitor_instance.application_version; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_monitor_instance.application_version IS '应用版本';


--
-- Name: COLUMN t_sys_monitor_instance.first_seen_time; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_monitor_instance.first_seen_time IS '首次发现时间';


--
-- Name: COLUMN t_sys_monitor_instance.last_seen_time; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_monitor_instance.last_seen_time IS '最后发现时间';


--
-- Name: COLUMN t_sys_monitor_instance.last_start_time; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_monitor_instance.last_start_time IS '最后启动时间';


--
-- Name: COLUMN t_sys_monitor_instance.lifecycle; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_monitor_instance.lifecycle IS '实例生命周期：ACTIVE/RETIRED';


--
-- Name: COLUMN t_sys_monitor_instance.retired_at; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_monitor_instance.retired_at IS '退役时间';


--
-- Name: t_sys_monitor_instance_history; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.t_sys_monitor_instance_history (
    id bigint NOT NULL,
    instance_id character varying(100) NOT NULL,
    host_id character varying(100) NOT NULL,
    sample_bucket timestamp without time zone NOT NULL,
    sample_time timestamp without time zone NOT NULL,
    process_cpu numeric(8,6),
    heap_used bigint,
    heap_max bigint,
    thread_count integer,
    blocked_thread_count integer,
    gc_count bigint,
    gc_duration_ms bigint,
    http_request_rate numeric(20,4),
    http_4xx_rate numeric(20,4),
    http_5xx_rate numeric(20,4),
    http_p95_ms numeric(20,4),
    http_p99_ms numeric(20,4),
    db_active integer,
    db_max integer,
    db_waiting integer,
    health_status character varying(30),
    database_status character varying(30),
    redis_status character varying(30)
);


--
-- Name: TABLE t_sys_monitor_instance_history; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON TABLE public.t_sys_monitor_instance_history IS '应用实例监控历史';


--
-- Name: COLUMN t_sys_monitor_instance_history.id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_monitor_instance_history.id IS 'ID';


--
-- Name: COLUMN t_sys_monitor_instance_history.instance_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_monitor_instance_history.instance_id IS '应用实例稳定标识';


--
-- Name: COLUMN t_sys_monitor_instance_history.host_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_monitor_instance_history.host_id IS '运行主机稳定标识';


--
-- Name: COLUMN t_sys_monitor_instance_history.sample_bucket; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_monitor_instance_history.sample_bucket IS '采样时间桶';


--
-- Name: COLUMN t_sys_monitor_instance_history.sample_time; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_monitor_instance_history.sample_time IS '采样时间';


--
-- Name: COLUMN t_sys_monitor_instance_history.process_cpu; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_monitor_instance_history.process_cpu IS 'JVM 进程 CPU 使用率';


--
-- Name: COLUMN t_sys_monitor_instance_history.heap_used; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_monitor_instance_history.heap_used IS 'JVM 堆内存已用字节数';


--
-- Name: COLUMN t_sys_monitor_instance_history.heap_max; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_monitor_instance_history.heap_max IS 'JVM 堆内存上限字节数';


--
-- Name: COLUMN t_sys_monitor_instance_history.thread_count; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_monitor_instance_history.thread_count IS 'JVM 线程数';


--
-- Name: COLUMN t_sys_monitor_instance_history.blocked_thread_count; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_monitor_instance_history.blocked_thread_count IS 'JVM 阻塞线程数';


--
-- Name: COLUMN t_sys_monitor_instance_history.gc_count; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_monitor_instance_history.gc_count IS 'GC 累计次数';


--
-- Name: COLUMN t_sys_monitor_instance_history.gc_duration_ms; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_monitor_instance_history.gc_duration_ms IS 'GC 累计耗时毫秒数';


--
-- Name: COLUMN t_sys_monitor_instance_history.http_request_rate; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_monitor_instance_history.http_request_rate IS 'HTTP 每秒请求数';


--
-- Name: COLUMN t_sys_monitor_instance_history.http_4xx_rate; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_monitor_instance_history.http_4xx_rate IS 'HTTP 4xx 每秒请求数';


--
-- Name: COLUMN t_sys_monitor_instance_history.http_5xx_rate; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_monitor_instance_history.http_5xx_rate IS 'HTTP 5xx 每秒请求数';


--
-- Name: COLUMN t_sys_monitor_instance_history.http_p95_ms; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_monitor_instance_history.http_p95_ms IS 'HTTP P95 耗时毫秒数';


--
-- Name: COLUMN t_sys_monitor_instance_history.http_p99_ms; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_monitor_instance_history.http_p99_ms IS 'HTTP P99 耗时毫秒数';


--
-- Name: COLUMN t_sys_monitor_instance_history.db_active; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_monitor_instance_history.db_active IS '数据库连接池活跃连接数';


--
-- Name: COLUMN t_sys_monitor_instance_history.db_max; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_monitor_instance_history.db_max IS '数据库连接池最大连接数';


--
-- Name: COLUMN t_sys_monitor_instance_history.db_waiting; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_monitor_instance_history.db_waiting IS '数据库连接池等待线程数';


--
-- Name: COLUMN t_sys_monitor_instance_history.health_status; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_monitor_instance_history.health_status IS '应用健康状态';


--
-- Name: COLUMN t_sys_monitor_instance_history.database_status; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_monitor_instance_history.database_status IS '数据库健康状态';


--
-- Name: COLUMN t_sys_monitor_instance_history.redis_status; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_monitor_instance_history.redis_status IS 'Redis 健康状态';


--
-- Name: t_sys_number_counter; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.t_sys_number_counter (
    rule_key character varying(200) NOT NULL,
    scope_key character varying(100) NOT NULL,
    period_key character varying(20) NOT NULL,
    current_value bigint NOT NULL,
    update_time timestamp without time zone DEFAULT now() NOT NULL,
    CONSTRAINT ck_sys_number_counter_value CHECK ((current_value >= 1))
);


--
-- Name: TABLE t_sys_number_counter; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON TABLE public.t_sys_number_counter IS '编号流水计数器';


--
-- Name: COLUMN t_sys_number_counter.rule_key; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_number_counter.rule_key IS '稳定规则键';


--
-- Name: COLUMN t_sys_number_counter.scope_key; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_number_counter.scope_key IS '流水作用域键';


--
-- Name: COLUMN t_sys_number_counter.period_key; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_number_counter.period_key IS '重置周期键';


--
-- Name: COLUMN t_sys_number_counter.current_value; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_number_counter.current_value IS '当前流水值';


--
-- Name: COLUMN t_sys_number_counter.update_time; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_number_counter.update_time IS '更新时间';


--
-- Name: t_sys_number_reference; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.t_sys_number_reference (
    id bigint NOT NULL,
    reference_key character varying(200) NOT NULL,
    feature_id bigint NOT NULL,
    name character varying(100) NOT NULL,
    default_rule_key character varying(200),
    system_preset boolean DEFAULT false NOT NULL,
    description character varying(500),
    create_time timestamp without time zone,
    update_time timestamp without time zone,
    create_user bigint,
    update_user bigint,
    version integer DEFAULT 0 NOT NULL
);


--
-- Name: TABLE t_sys_number_reference; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON TABLE public.t_sys_number_reference IS '编号引用';


--
-- Name: COLUMN t_sys_number_reference.id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_number_reference.id IS 'ID';


--
-- Name: COLUMN t_sys_number_reference.reference_key; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_number_reference.reference_key IS '稳定编号引用键';


--
-- Name: COLUMN t_sys_number_reference.feature_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_number_reference.feature_id IS '所属功能ID';


--
-- Name: COLUMN t_sys_number_reference.name; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_number_reference.name IS '名称';


--
-- Name: COLUMN t_sys_number_reference.default_rule_key; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_number_reference.default_rule_key IS '默认编号规则键';


--
-- Name: COLUMN t_sys_number_reference.system_preset; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_number_reference.system_preset IS '是否系统预置';


--
-- Name: COLUMN t_sys_number_reference.description; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_number_reference.description IS '描述';


--
-- Name: COLUMN t_sys_number_reference.create_time; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_number_reference.create_time IS '创建时间';


--
-- Name: COLUMN t_sys_number_reference.update_time; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_number_reference.update_time IS '更新时间';


--
-- Name: COLUMN t_sys_number_reference.create_user; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_number_reference.create_user IS '创建人';


--
-- Name: COLUMN t_sys_number_reference.update_user; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_number_reference.update_user IS '修改人';


--
-- Name: COLUMN t_sys_number_reference.version; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_number_reference.version IS '乐观锁版本号';


--
-- Name: t_sys_number_rule; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.t_sys_number_rule (
    id bigint NOT NULL,
    rule_key character varying(200) NOT NULL,
    name character varying(100) NOT NULL,
    pattern character varying(200) NOT NULL,
    scope_type character varying(20) NOT NULL,
    reset_period character varying(20) NOT NULL,
    start_value bigint DEFAULT 1 NOT NULL,
    enabled boolean DEFAULT true NOT NULL,
    system_preset boolean DEFAULT false NOT NULL,
    description character varying(500),
    create_time timestamp without time zone,
    update_time timestamp without time zone,
    create_user bigint,
    update_user bigint,
    version integer DEFAULT 0 NOT NULL,
    reference_key character varying(200) NOT NULL,
    CONSTRAINT ck_sys_number_rule_reset CHECK (((reset_period)::text = ANY ((ARRAY['NEVER'::character varying, 'YEAR'::character varying, 'MONTH'::character varying, 'DAY'::character varying])::text[]))),
    CONSTRAINT ck_sys_number_rule_scope CHECK (((scope_type)::text = ANY ((ARRAY['GLOBAL'::character varying, 'ORG'::character varying, 'CATEGORY'::character varying])::text[]))),
    CONSTRAINT ck_sys_number_rule_start CHECK (((start_value >= 1) AND (start_value <= 2147483647)))
);


--
-- Name: TABLE t_sys_number_rule; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON TABLE public.t_sys_number_rule IS '编号规则';


--
-- Name: COLUMN t_sys_number_rule.id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_number_rule.id IS 'ID';


--
-- Name: COLUMN t_sys_number_rule.rule_key; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_number_rule.rule_key IS '稳定规则键';


--
-- Name: COLUMN t_sys_number_rule.name; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_number_rule.name IS '名称';


--
-- Name: COLUMN t_sys_number_rule.pattern; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_number_rule.pattern IS '编号模板';


--
-- Name: COLUMN t_sys_number_rule.scope_type; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_number_rule.scope_type IS '流水作用域：GLOBAL全局、ORG组织、CATEGORY分类';


--
-- Name: COLUMN t_sys_number_rule.reset_period; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_number_rule.reset_period IS '重置周期：NEVER不重置、YEAR按年、MONTH按月、DAY按日';


--
-- Name: COLUMN t_sys_number_rule.start_value; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_number_rule.start_value IS '新分段起始流水值';


--
-- Name: COLUMN t_sys_number_rule.enabled; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_number_rule.enabled IS '启用状态';


--
-- Name: COLUMN t_sys_number_rule.system_preset; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_number_rule.system_preset IS '是否系统预置';


--
-- Name: COLUMN t_sys_number_rule.description; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_number_rule.description IS '描述';


--
-- Name: COLUMN t_sys_number_rule.create_time; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_number_rule.create_time IS '创建时间';


--
-- Name: COLUMN t_sys_number_rule.update_time; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_number_rule.update_time IS '更新时间';


--
-- Name: COLUMN t_sys_number_rule.create_user; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_number_rule.create_user IS '创建人';


--
-- Name: COLUMN t_sys_number_rule.update_user; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_number_rule.update_user IS '修改人';


--
-- Name: COLUMN t_sys_number_rule.version; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_number_rule.version IS '乐观锁版本号';


--
-- Name: COLUMN t_sys_number_rule.reference_key; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_number_rule.reference_key IS '所属编号引用键';


--
-- Name: t_sys_number_rule_segment; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.t_sys_number_rule_segment (
    id bigint NOT NULL,
    rule_key character varying(200) NOT NULL,
    sort integer NOT NULL,
    segment_type character varying(20) NOT NULL,
    value character varying(200),
    format character varying(20),
    length integer,
    separator character varying(10) DEFAULT ''::character varying NOT NULL,
    CONSTRAINT ck_sys_number_rule_segment_length CHECK (((length IS NULL) OR ((length >= 1) AND (length <= 18)))),
    CONSTRAINT ck_sys_number_rule_segment_sort CHECK ((sort > 0)),
    CONSTRAINT ck_sys_number_rule_segment_type CHECK (((segment_type)::text = ANY ((ARRAY['FIXED'::character varying, 'VARIABLE'::character varying, 'DATE'::character varying, 'SEQUENCE'::character varying])::text[])))
);


--
-- Name: TABLE t_sys_number_rule_segment; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON TABLE public.t_sys_number_rule_segment IS '编号规则格式段';


--
-- Name: COLUMN t_sys_number_rule_segment.id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_number_rule_segment.id IS 'ID';


--
-- Name: COLUMN t_sys_number_rule_segment.rule_key; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_number_rule_segment.rule_key IS '编号规则键';


--
-- Name: COLUMN t_sys_number_rule_segment.sort; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_number_rule_segment.sort IS '顺序';


--
-- Name: COLUMN t_sys_number_rule_segment.segment_type; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_number_rule_segment.segment_type IS '段类型';


--
-- Name: COLUMN t_sys_number_rule_segment.value; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_number_rule_segment.value IS '固定值或受控变量键';


--
-- Name: COLUMN t_sys_number_rule_segment.format; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_number_rule_segment.format IS '日期格式';


--
-- Name: COLUMN t_sys_number_rule_segment.length; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_number_rule_segment.length IS '流水位数';


--
-- Name: COLUMN t_sys_number_rule_segment.separator; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_number_rule_segment.separator IS '段后分隔符';


--
-- Name: t_sys_openapi_application; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.t_sys_openapi_application (
    id bigint NOT NULL,
    number character varying(100) NOT NULL,
    name character varying(200) NOT NULL,
    enabled boolean DEFAULT false NOT NULL,
    proxy_user_id bigint NOT NULL,
    proxy_org_id bigint NOT NULL,
    authentication_type character varying(30) DEFAULT 'HMAC_SHA256'::character varying NOT NULL,
    encryption_algorithm character varying(30) NOT NULL,
    ip_policy_mode character varying(20) DEFAULT 'DISABLED'::character varying NOT NULL,
    ip_ranges text,
    description character varying(500),
    create_time timestamp without time zone DEFAULT now(),
    update_time timestamp without time zone,
    create_user bigint,
    update_user bigint,
    version integer DEFAULT 0 NOT NULL,
    CONSTRAINT ck_sys_openapi_application_auth CHECK (((authentication_type)::text = 'HMAC_SHA256'::text)),
    CONSTRAINT ck_sys_openapi_application_encryption CHECK (((encryption_algorithm)::text = ANY ((ARRAY['NONE'::character varying, 'AES_256_GCM'::character varying, 'SM4_GCM'::character varying])::text[]))),
    CONSTRAINT ck_sys_openapi_application_ip_mode CHECK (((ip_policy_mode)::text = ANY ((ARRAY['DISABLED'::character varying, 'WHITELIST'::character varying, 'BLACKLIST'::character varying])::text[])))
);


--
-- Name: TABLE t_sys_openapi_application; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON TABLE public.t_sys_openapi_application IS 'OpenAPI 第三方应用';


--
-- Name: COLUMN t_sys_openapi_application.proxy_user_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_openapi_application.proxy_user_id IS '外部调用建立业务上下文时使用的普通用户';


--
-- Name: COLUMN t_sys_openapi_application.proxy_org_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_openapi_application.proxy_org_id IS '外部调用固定组织，不跟随代理用户浏览器会话';


--
-- Name: COLUMN t_sys_openapi_application.ip_ranges; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_openapi_application.ip_ranges IS '每行一个 IPv4/IPv6 地址或 CIDR 网段';


--
-- Name: t_sys_openapi_credential; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.t_sys_openapi_credential (
    id bigint NOT NULL,
    application_id bigint NOT NULL,
    key_id character varying(100) NOT NULL,
    name character varying(200) NOT NULL,
    enabled boolean DEFAULT true NOT NULL,
    encryption_algorithm character varying(30) NOT NULL,
    signing_secret_cipher text NOT NULL,
    request_encryption_key_cipher text,
    response_encryption_key_cipher text,
    expires_at timestamp without time zone,
    last_used_at timestamp without time zone,
    create_time timestamp without time zone DEFAULT now(),
    update_time timestamp without time zone,
    create_user bigint,
    update_user bigint,
    version integer DEFAULT 0 NOT NULL,
    CONSTRAINT ck_sys_openapi_credential_encryption CHECK (((encryption_algorithm)::text = ANY ((ARRAY['NONE'::character varying, 'AES_256_GCM'::character varying, 'SM4_GCM'::character varying])::text[]))),
    CONSTRAINT ck_sys_openapi_credential_encryption_keys CHECK (((((encryption_algorithm)::text = 'NONE'::text) AND (request_encryption_key_cipher IS NULL) AND (response_encryption_key_cipher IS NULL)) OR (((encryption_algorithm)::text = ANY ((ARRAY['AES_256_GCM'::character varying, 'SM4_GCM'::character varying])::text[])) AND (request_encryption_key_cipher IS NOT NULL) AND (response_encryption_key_cipher IS NOT NULL))))
);


--
-- Name: TABLE t_sys_openapi_credential; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON TABLE public.t_sys_openapi_credential IS 'OpenAPI 独立凭据包；三个密钥均使用部署密钥加密存储';


--
-- Name: t_sys_openapi_grant; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.t_sys_openapi_grant (
    id bigint NOT NULL,
    application_id bigint NOT NULL,
    operation_key character varying(200) NOT NULL,
    create_time timestamp without time zone DEFAULT now(),
    create_user bigint,
    update_time timestamp without time zone,
    update_user bigint
);


--
-- Name: TABLE t_sys_openapi_grant; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON TABLE public.t_sys_openapi_grant IS '第三方应用的 API 操作授权';


--
-- Name: COLUMN t_sys_openapi_grant.update_time; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_openapi_grant.update_time IS '更新时间';


--
-- Name: COLUMN t_sys_openapi_grant.update_user; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_openapi_grant.update_user IS '更新用户';


--
-- Name: t_sys_openapi_invocation_log; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.t_sys_openapi_invocation_log (
    id bigint NOT NULL,
    request_time timestamp without time zone NOT NULL,
    application_id bigint,
    application_number character varying(100),
    credential_key_id character varying(100),
    operation_key character varying(200),
    request_id character varying(100),
    trace_id character varying(100),
    client_ip character varying(128),
    result_type character varying(30) NOT NULL,
    result_code integer,
    duration_ms bigint NOT NULL,
    request_bytes integer NOT NULL,
    response_bytes integer NOT NULL,
    error_message character varying(500),
    request_body text,
    response_body text,
    request_body_truncated boolean DEFAULT false NOT NULL,
    response_body_truncated boolean DEFAULT false NOT NULL,
    CONSTRAINT ck_sys_openapi_invocation_request_body_length CHECK (request_body IS NULL OR octet_length(request_body) <= 16384),
    CONSTRAINT ck_sys_openapi_invocation_response_body_length CHECK (response_body IS NULL OR octet_length(response_body) <= 16384),
    CONSTRAINT ck_sys_openapi_invocation_result CHECK (((result_type)::text = ANY ((ARRAY['SUCCESS'::character varying, 'AUTHENTICATION_FAILED'::character varying, 'ACCESS_DENIED'::character varying, 'BUSINESS_FAILED'::character varying, 'SYSTEM_FAILED'::character varying])::text[])))
)
PARTITION BY RANGE (request_time);


--
-- Name: TABLE t_sys_openapi_invocation_log; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON TABLE public.t_sys_openapi_invocation_log IS 'OpenAPI 调用审计，正文仅保存递归脱敏后各不超过16 KiB的业务副本，不保存凭据';
COMMENT ON COLUMN public.t_sys_openapi_invocation_log.request_body IS '脱敏请求正文，历史记录或未安全采集时为空';
COMMENT ON COLUMN public.t_sys_openapi_invocation_log.response_body IS '加密前完整业务响应的脱敏副本，历史记录或未安全采集时为空';
COMMENT ON COLUMN public.t_sys_openapi_invocation_log.request_body_truncated IS '脱敏请求正文是否超过16 KiB并已截断';
COMMENT ON COLUMN public.t_sys_openapi_invocation_log.response_body_truncated IS '脱敏响应正文是否超过16 KiB并已截断';


--
-- Name: t_sys_openapi_invocation_log_default; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.t_sys_openapi_invocation_log_default (
    id bigint NOT NULL,
    request_time timestamp without time zone NOT NULL,
    application_id bigint,
    application_number character varying(100),
    credential_key_id character varying(100),
    operation_key character varying(200),
    request_id character varying(100),
    trace_id character varying(100),
    client_ip character varying(128),
    result_type character varying(30) NOT NULL,
    result_code integer,
    duration_ms bigint NOT NULL,
    request_bytes integer NOT NULL,
    response_bytes integer NOT NULL,
    error_message character varying(500),
    request_body text,
    response_body text,
    request_body_truncated boolean DEFAULT false NOT NULL,
    response_body_truncated boolean DEFAULT false NOT NULL,
    CONSTRAINT ck_sys_openapi_invocation_request_body_length CHECK (request_body IS NULL OR octet_length(request_body) <= 16384),
    CONSTRAINT ck_sys_openapi_invocation_response_body_length CHECK (response_body IS NULL OR octet_length(response_body) <= 16384),
    CONSTRAINT ck_sys_openapi_invocation_result CHECK (((result_type)::text = ANY ((ARRAY['SUCCESS'::character varying, 'AUTHENTICATION_FAILED'::character varying, 'ACCESS_DENIED'::character varying, 'BUSINESS_FAILED'::character varying, 'SYSTEM_FAILED'::character varying])::text[])))
);


--
-- Name: t_sys_openapi_invocation_log_history; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.t_sys_openapi_invocation_log_history (
    id bigint NOT NULL,
    request_time timestamp without time zone NOT NULL,
    application_id bigint,
    application_number character varying(100),
    credential_key_id character varying(100),
    operation_key character varying(200),
    request_id character varying(100),
    trace_id character varying(100),
    client_ip character varying(128),
    result_type character varying(30) NOT NULL,
    result_code integer,
    duration_ms bigint NOT NULL,
    request_bytes integer NOT NULL,
    response_bytes integer NOT NULL,
    error_message character varying(500),
    request_body text,
    response_body text,
    request_body_truncated boolean DEFAULT false NOT NULL,
    response_body_truncated boolean DEFAULT false NOT NULL,
    CONSTRAINT ck_sys_openapi_invocation_request_body_length CHECK (request_body IS NULL OR octet_length(request_body) <= 16384),
    CONSTRAINT ck_sys_openapi_invocation_response_body_length CHECK (response_body IS NULL OR octet_length(response_body) <= 16384),
    CONSTRAINT ck_sys_openapi_invocation_result CHECK (((result_type)::text = ANY ((ARRAY['SUCCESS'::character varying, 'AUTHENTICATION_FAILED'::character varying, 'ACCESS_DENIED'::character varying, 'BUSINESS_FAILED'::character varying, 'SYSTEM_FAILED'::character varying])::text[])))
)
PARTITION BY RANGE (request_time);


--
-- Name: TABLE t_sys_openapi_invocation_log_history; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON TABLE public.t_sys_openapi_invocation_log_history IS 'OpenAPI 历史调用审计（月度分区父表），正文仅保留脱敏业务副本';
COMMENT ON COLUMN public.t_sys_openapi_invocation_log_history.request_body IS '脱敏请求正文，历史记录或未安全采集时为空';
COMMENT ON COLUMN public.t_sys_openapi_invocation_log_history.response_body IS '加密前完整业务响应的脱敏副本，历史记录或未安全采集时为空';
COMMENT ON COLUMN public.t_sys_openapi_invocation_log_history.request_body_truncated IS '脱敏请求正文是否超过16 KiB并已截断';
COMMENT ON COLUMN public.t_sys_openapi_invocation_log_history.response_body_truncated IS '脱敏响应正文是否超过16 KiB并已截断';


--
-- Name: t_sys_openapi_release; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.t_sys_openapi_release (
    id bigint NOT NULL,
    api_number character varying(120) NOT NULL,
    api_version character varying(30) NOT NULL,
    operation_key character varying(200) NOT NULL,
    name character varying(200) NOT NULL,
    http_method character varying(10) NOT NULL,
    path character varying(500) NOT NULL,
    status character varying(20) DEFAULT 'DRAFT'::character varying NOT NULL,
    description character varying(1000),
    request_schema jsonb NOT NULL,
    response_schema jsonb NOT NULL,
    documentation text,
    system_preset boolean DEFAULT true NOT NULL,
    create_time timestamp without time zone DEFAULT now(),
    update_time timestamp without time zone,
    create_user bigint,
    update_user bigint,
    version integer DEFAULT 0 NOT NULL,
    domain_key character varying(100) NOT NULL,
    domain_name character varying(200) NOT NULL,
    application_key character varying(100) NOT NULL,
    application_name character varying(200) NOT NULL,
    feature_key character varying(100) NOT NULL,
    feature_name character varying(200) NOT NULL,
    request_example jsonb,
    response_example jsonb,
    CONSTRAINT ck_sys_openapi_release_method CHECK (((http_method)::text = ANY ((ARRAY['GET'::character varying, 'POST'::character varying, 'PUT'::character varying, 'DELETE'::character varying, 'PATCH'::character varying])::text[]))),
    CONSTRAINT ck_sys_openapi_release_status CHECK (((status)::text = ANY ((ARRAY['DRAFT'::character varying, 'PUBLISHED'::character varying, 'OFFLINE'::character varying])::text[])))
);


--
-- Name: TABLE t_sys_openapi_release; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON TABLE public.t_sys_openapi_release IS '由代码显式注册并通过迁移发布的 OpenAPI 版本目录';


--
-- Name: COLUMN t_sys_openapi_release.domain_key; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_openapi_release.domain_key IS 'API 归属领域稳定编码';


--
-- Name: COLUMN t_sys_openapi_release.application_key; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_openapi_release.application_key IS 'API 归属应用稳定编码';


--
-- Name: COLUMN t_sys_openapi_release.feature_key; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_openapi_release.feature_key IS 'API 归属功能稳定编码';


--
-- Name: COLUMN t_sys_openapi_release.request_example; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_openapi_release.request_example IS 'API 文档和管理端业务试调使用的显式请求示例';


--
-- Name: COLUMN t_sys_openapi_release.response_example; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_openapi_release.response_example IS 'API 文档使用的显式响应 JSON 示例';


--
-- Name: t_sys_operate_log; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.t_sys_operate_log (
    id bigint NOT NULL,
    biz_name character varying(256),
    success boolean DEFAULT true NOT NULL,
    error_msg text,
    request_method character varying(32),
    request_uri character varying(512),
    ip character varying(64),
    user_agent character varying(1024),
    class_name character varying(256),
    method_name character varying(128),
    duration_ms bigint,
    request_params text,
    response_body text,
    user_id bigint,
    username character varying(128),
    trace_id character varying(64),
    create_time timestamp without time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    update_time timestamp without time zone,
    create_user bigint,
    update_user bigint
)
PARTITION BY RANGE (create_time);


--
-- Name: TABLE t_sys_operate_log; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON TABLE public.t_sys_operate_log IS '系统服务-操作日志（在线分区父表）';


--
-- Name: COLUMN t_sys_operate_log.id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_operate_log.id IS 'ID';


--
-- Name: COLUMN t_sys_operate_log.biz_name; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_operate_log.biz_name IS '业务名称';


--
-- Name: COLUMN t_sys_operate_log.success; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_operate_log.success IS '是否成功';


--
-- Name: COLUMN t_sys_operate_log.error_msg; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_operate_log.error_msg IS '错误信息';


--
-- Name: COLUMN t_sys_operate_log.request_method; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_operate_log.request_method IS '请求方法';


--
-- Name: COLUMN t_sys_operate_log.request_uri; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_operate_log.request_uri IS '请求URI';


--
-- Name: COLUMN t_sys_operate_log.ip; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_operate_log.ip IS 'IP地址';


--
-- Name: COLUMN t_sys_operate_log.user_agent; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_operate_log.user_agent IS 'User-Agent';


--
-- Name: COLUMN t_sys_operate_log.class_name; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_operate_log.class_name IS '类名';


--
-- Name: COLUMN t_sys_operate_log.method_name; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_operate_log.method_name IS '方法名';


--
-- Name: COLUMN t_sys_operate_log.duration_ms; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_operate_log.duration_ms IS '耗时(ms)';


--
-- Name: COLUMN t_sys_operate_log.request_params; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_operate_log.request_params IS '请求参数';


--
-- Name: COLUMN t_sys_operate_log.response_body; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_operate_log.response_body IS '响应内容';


--
-- Name: COLUMN t_sys_operate_log.user_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_operate_log.user_id IS '用户ID';


--
-- Name: COLUMN t_sys_operate_log.username; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_operate_log.username IS '用户名';


--
-- Name: COLUMN t_sys_operate_log.trace_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_operate_log.trace_id IS '链路追踪ID';


--
-- Name: COLUMN t_sys_operate_log.create_time; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_operate_log.create_time IS '创建时间';


--
-- Name: COLUMN t_sys_operate_log.update_time; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_operate_log.update_time IS '更新时间';


--
-- Name: COLUMN t_sys_operate_log.create_user; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_operate_log.create_user IS '创建人';


--
-- Name: COLUMN t_sys_operate_log.update_user; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_operate_log.update_user IS '修改人';


--
-- Name: t_sys_operate_log_default; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.t_sys_operate_log_default (
    id bigint NOT NULL,
    biz_name character varying(256),
    success boolean DEFAULT true NOT NULL,
    error_msg text,
    request_method character varying(32),
    request_uri character varying(512),
    ip character varying(64),
    user_agent character varying(1024),
    class_name character varying(256),
    method_name character varying(128),
    duration_ms bigint,
    request_params text,
    response_body text,
    user_id bigint,
    username character varying(128),
    trace_id character varying(64),
    create_time timestamp without time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    update_time timestamp without time zone,
    create_user bigint,
    update_user bigint
);


--
-- Name: t_sys_operate_log_history; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.t_sys_operate_log_history (
    id bigint NOT NULL,
    biz_name character varying(256),
    success boolean DEFAULT true NOT NULL,
    error_msg text,
    request_method character varying(32),
    request_uri character varying(512),
    ip character varying(64),
    user_agent character varying(1024),
    class_name character varying(256),
    method_name character varying(128),
    duration_ms bigint,
    request_params text,
    response_body text,
    user_id bigint,
    username character varying(128),
    trace_id character varying(64),
    create_time timestamp without time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    update_time timestamp without time zone,
    create_user bigint,
    update_user bigint
)
PARTITION BY RANGE (create_time);


--
-- Name: TABLE t_sys_operate_log_history; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON TABLE public.t_sys_operate_log_history IS '系统服务-操作日志（历史分区父表）';


--
-- Name: COLUMN t_sys_operate_log_history.id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_operate_log_history.id IS 'ID';


--
-- Name: COLUMN t_sys_operate_log_history.biz_name; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_operate_log_history.biz_name IS '业务名称';


--
-- Name: COLUMN t_sys_operate_log_history.success; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_operate_log_history.success IS '是否成功';


--
-- Name: COLUMN t_sys_operate_log_history.error_msg; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_operate_log_history.error_msg IS '错误信息';


--
-- Name: COLUMN t_sys_operate_log_history.request_method; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_operate_log_history.request_method IS '请求方法';


--
-- Name: COLUMN t_sys_operate_log_history.request_uri; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_operate_log_history.request_uri IS '请求URI';


--
-- Name: COLUMN t_sys_operate_log_history.ip; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_operate_log_history.ip IS 'IP地址';


--
-- Name: COLUMN t_sys_operate_log_history.user_agent; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_operate_log_history.user_agent IS 'User-Agent';


--
-- Name: COLUMN t_sys_operate_log_history.class_name; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_operate_log_history.class_name IS '类名';


--
-- Name: COLUMN t_sys_operate_log_history.method_name; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_operate_log_history.method_name IS '方法名';


--
-- Name: COLUMN t_sys_operate_log_history.duration_ms; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_operate_log_history.duration_ms IS '耗时(ms)';


--
-- Name: COLUMN t_sys_operate_log_history.request_params; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_operate_log_history.request_params IS '请求参数';


--
-- Name: COLUMN t_sys_operate_log_history.response_body; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_operate_log_history.response_body IS '响应内容';


--
-- Name: COLUMN t_sys_operate_log_history.user_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_operate_log_history.user_id IS '用户ID';


--
-- Name: COLUMN t_sys_operate_log_history.username; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_operate_log_history.username IS '用户名';


--
-- Name: COLUMN t_sys_operate_log_history.trace_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_operate_log_history.trace_id IS '链路追踪ID';


--
-- Name: COLUMN t_sys_operate_log_history.create_time; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_operate_log_history.create_time IS '创建时间';


--
-- Name: COLUMN t_sys_operate_log_history.update_time; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_operate_log_history.update_time IS '更新时间';


--
-- Name: COLUMN t_sys_operate_log_history.create_user; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_operate_log_history.create_user IS '创建人';


--
-- Name: COLUMN t_sys_operate_log_history.update_user; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_operate_log_history.update_user IS '修改人';


--
-- Name: t_sys_org; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.t_sys_org (
    id bigint NOT NULL,
    name character varying(255) NOT NULL,
    number character varying(255) NOT NULL,
    parent_id bigint,
    sort integer DEFAULT 99,
    create_time timestamp without time zone DEFAULT now(),
    update_time timestamp without time zone DEFAULT now(),
    create_user bigint,
    update_user bigint,
    number_path character varying(2000) NOT NULL,
    name_path character varying(2000) NOT NULL,
    org_type character varying(20) DEFAULT 'COMPANY'::character varying NOT NULL,
    enabled boolean DEFAULT true NOT NULL,
    archived boolean DEFAULT false NOT NULL,
    archived_at timestamp without time zone,
    description character varying(500),
    version integer DEFAULT 0 NOT NULL,
    CONSTRAINT ck_sys_org_archive_state CHECK (((NOT archived) OR (NOT enabled))),
    CONSTRAINT ck_sys_org_archive_time CHECK (((archived AND (archived_at IS NOT NULL)) OR ((NOT archived) AND (archived_at IS NULL)))),
    CONSTRAINT ck_sys_org_parent_self CHECK (((parent_id IS NULL) OR (parent_id <> id))),
    CONSTRAINT ck_sys_org_type CHECK (((org_type)::text = ANY ((ARRAY['GROUP'::character varying, 'COMPANY'::character varying, 'DEPARTMENT'::character varying])::text[])))
);


--
-- Name: TABLE t_sys_org; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON TABLE public.t_sys_org IS '组织';


--
-- Name: COLUMN t_sys_org.id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_org.id IS 'ID';


--
-- Name: COLUMN t_sys_org.name; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_org.name IS '名称';


--
-- Name: COLUMN t_sys_org.number; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_org.number IS '编码';


--
-- Name: COLUMN t_sys_org.parent_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_org.parent_id IS '父级ID';


--
-- Name: COLUMN t_sys_org.sort; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_org.sort IS '排序';


--
-- Name: COLUMN t_sys_org.create_time; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_org.create_time IS '创建时间';


--
-- Name: COLUMN t_sys_org.update_time; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_org.update_time IS '更新时间';


--
-- Name: COLUMN t_sys_org.create_user; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_org.create_user IS '创建人';


--
-- Name: COLUMN t_sys_org.update_user; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_org.update_user IS '修改人';


--
-- Name: COLUMN t_sys_org.number_path; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_org.number_path IS '长编码';


--
-- Name: COLUMN t_sys_org.name_path; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_org.name_path IS '长名称';


--
-- Name: COLUMN t_sys_org.org_type; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_org.org_type IS '组织类型';


--
-- Name: COLUMN t_sys_org.enabled; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_org.enabled IS '使用状态';


--
-- Name: COLUMN t_sys_org.archived; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_org.archived IS '封存状态';


--
-- Name: COLUMN t_sys_org.archived_at; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_org.archived_at IS '封存时间';


--
-- Name: COLUMN t_sys_org.description; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_org.description IS '描述';


--
-- Name: COLUMN t_sys_org.version; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_org.version IS '乐观锁版本号';


--
-- Name: t_sys_param; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.t_sys_param (
    id bigint NOT NULL,
    number character varying(100) NOT NULL,
    name character varying(200) NOT NULL,
    value text,
    description character varying(500),
    create_time timestamp without time zone,
    update_time timestamp without time zone,
    create_user bigint,
    update_user bigint,
    is_system boolean DEFAULT false NOT NULL,
    version integer DEFAULT 0 NOT NULL,
    feature_id bigint
);


--
-- Name: TABLE t_sys_param; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON TABLE public.t_sys_param IS '系统参数';


--
-- Name: COLUMN t_sys_param.id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_param.id IS 'ID';


--
-- Name: COLUMN t_sys_param.number; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_param.number IS '编码';


--
-- Name: COLUMN t_sys_param.name; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_param.name IS '名称';


--
-- Name: COLUMN t_sys_param.value; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_param.value IS '参数值';


--
-- Name: COLUMN t_sys_param.description; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_param.description IS '描述';


--
-- Name: COLUMN t_sys_param.create_time; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_param.create_time IS '创建时间';


--
-- Name: COLUMN t_sys_param.update_time; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_param.update_time IS '更新时间';


--
-- Name: COLUMN t_sys_param.create_user; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_param.create_user IS '创建人';


--
-- Name: COLUMN t_sys_param.update_user; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_param.update_user IS '修改人';


--
-- Name: COLUMN t_sys_param.is_system; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_param.is_system IS '是否系统内置';


--
-- Name: COLUMN t_sys_param.version; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_param.version IS '乐观锁版本号';


--
-- Name: COLUMN t_sys_param.feature_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_param.feature_id IS '所属功能ID；为空表示全局参数';


--
-- Name: t_sys_permission; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.t_sys_permission (
    id bigint NOT NULL,
    name character varying(255) NOT NULL,
    number character varying(255) NOT NULL,
    create_time timestamp without time zone,
    update_time timestamp without time zone,
    create_user bigint,
    update_user bigint,
    version integer DEFAULT 0 NOT NULL,
    feature_id bigint,
    app_id bigint,
    source character varying(20) DEFAULT 'SYSTEM' NOT NULL,
    administrator_only boolean DEFAULT false NOT NULL,
    CONSTRAINT ck_sys_permission_source CHECK (source IN ('SYSTEM', 'CUSTOM') AND (NOT administrator_only OR source = 'SYSTEM')),
    CONSTRAINT ck_sys_permission_owner CHECK ((((feature_id IS NOT NULL) AND (app_id IS NULL)) OR ((feature_id IS NULL) AND (app_id IS NOT NULL))))
);

COMMENT ON COLUMN public.t_sys_permission.source IS '权限来源，SYSTEM 随版本交付，CUSTOM 由用户维护';
COMMENT ON COLUMN public.t_sys_permission.administrator_only IS '仅内置管理员可使用，不参与普通角色授权';


--
-- Name: TABLE t_sys_permission; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON TABLE public.t_sys_permission IS '权限';


--
-- Name: COLUMN t_sys_permission.id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_permission.id IS 'ID';


--
-- Name: COLUMN t_sys_permission.name; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_permission.name IS '名称';


--
-- Name: COLUMN t_sys_permission.number; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_permission.number IS '编码';


--
-- Name: COLUMN t_sys_permission.create_time; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_permission.create_time IS '创建时间';


--
-- Name: COLUMN t_sys_permission.update_time; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_permission.update_time IS '更新时间';


--
-- Name: COLUMN t_sys_permission.create_user; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_permission.create_user IS '创建人';


--
-- Name: COLUMN t_sys_permission.update_user; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_permission.update_user IS '修改人';


--
-- Name: COLUMN t_sys_permission.version; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_permission.version IS '乐观锁版本号';


--
-- Name: COLUMN t_sys_permission.feature_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_permission.feature_id IS '所属功能ID';


--
-- Name: COLUMN t_sys_permission.app_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_permission.app_id IS '所属应用ID，仅应用级权限使用';


--
-- Name: t_sys_role; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.t_sys_role (
    id bigint NOT NULL,
    name character varying(255) NOT NULL,
    number character varying(255) NOT NULL,
    create_time timestamp without time zone,
    update_time timestamp without time zone,
    create_user bigint,
    update_user bigint,
    version integer DEFAULT 0 NOT NULL,
    description character varying(500),
    default_data_scope character varying(32) DEFAULT 'SELF'::character varying NOT NULL
);


--
-- Name: TABLE t_sys_role; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON TABLE public.t_sys_role IS '角色';


--
-- Name: COLUMN t_sys_role.id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_role.id IS 'ID';


--
-- Name: COLUMN t_sys_role.name; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_role.name IS '名称';


--
-- Name: COLUMN t_sys_role.number; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_role.number IS '编码';


--
-- Name: COLUMN t_sys_role.create_time; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_role.create_time IS '创建时间';


--
-- Name: COLUMN t_sys_role.update_time; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_role.update_time IS '更新时间';


--
-- Name: COLUMN t_sys_role.create_user; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_role.create_user IS '创建人';


--
-- Name: COLUMN t_sys_role.update_user; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_role.update_user IS '修改人';


--
-- Name: COLUMN t_sys_role.version; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_role.version IS '乐观锁版本号';


--
-- Name: COLUMN t_sys_role.description; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_role.description IS '描述';


--
-- Name: t_sys_role_data_scope; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.t_sys_role_data_scope (
    id bigint NOT NULL,
    role_id bigint NOT NULL,
    resource_type character varying(128) NOT NULL,
    action character varying(32),
    scope_type character varying(32) NOT NULL,
    create_time timestamp without time zone,
    update_time timestamp without time zone,
    create_user bigint,
    update_user bigint,
    CONSTRAINT ck_role_data_scope_action CHECK (((action IS NULL) OR ((action)::text ~ '^[A-Z][A-Z0-9_]*$'::text))),
    CONSTRAINT ck_role_data_scope_type CHECK (((scope_type)::text = ANY ((ARRAY['ALL'::character varying, 'ORG_AND_CHILDREN'::character varying, 'ORG'::character varying, 'SELF'::character varying, 'CUSTOM_ORGS'::character varying])::text[])))
);


--
-- Name: t_sys_role_data_scope_org; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.t_sys_role_data_scope_org (
    id bigint NOT NULL,
    scope_rule_id bigint NOT NULL,
    org_id bigint NOT NULL,
    create_time timestamp without time zone,
    update_time timestamp without time zone,
    create_user bigint,
    update_user bigint
);


--
-- Name: t_sys_role_perms; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.t_sys_role_perms (
    id bigint NOT NULL,
    role_id bigint NOT NULL,
    permission_id bigint NOT NULL,
    create_time timestamp without time zone,
    update_time timestamp without time zone,
    create_user bigint,
    update_user bigint
);


--
-- Name: TABLE t_sys_role_perms; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON TABLE public.t_sys_role_perms IS '角色拥有的权限';


--
-- Name: COLUMN t_sys_role_perms.id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_role_perms.id IS 'ID';


--
-- Name: COLUMN t_sys_role_perms.role_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_role_perms.role_id IS '角色ID';


--
-- Name: COLUMN t_sys_role_perms.permission_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_role_perms.permission_id IS '权限ID';


--
-- Name: COLUMN t_sys_role_perms.create_time; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_role_perms.create_time IS '创建时间';


--
-- Name: COLUMN t_sys_role_perms.update_time; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_role_perms.update_time IS '更新时间';


--
-- Name: COLUMN t_sys_role_perms.create_user; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_role_perms.create_user IS '创建人';


--
-- Name: COLUMN t_sys_role_perms.update_user; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_role_perms.update_user IS '修改人';


--
-- Name: t_sys_script; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.t_sys_script (
    id bigint NOT NULL,
    number character varying(100) NOT NULL,
    name character varying(200) NOT NULL,
    content text NOT NULL,
    description character varying(500),
    create_time timestamp without time zone DEFAULT CURRENT_TIMESTAMP,
    update_time timestamp without time zone DEFAULT CURRENT_TIMESTAMP,
    create_user bigint,
    update_user bigint,
    version integer DEFAULT 0 NOT NULL
);


--
-- Name: TABLE t_sys_script; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON TABLE public.t_sys_script IS '脚本管理';


--
-- Name: COLUMN t_sys_script.id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_script.id IS 'ID';


--
-- Name: COLUMN t_sys_script.number; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_script.number IS '编码';


--
-- Name: COLUMN t_sys_script.name; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_script.name IS '名称';


--
-- Name: COLUMN t_sys_script.content; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_script.content IS '脚本内容';


--
-- Name: COLUMN t_sys_script.description; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_script.description IS '描述';


--
-- Name: COLUMN t_sys_script.create_time; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_script.create_time IS '创建时间';


--
-- Name: COLUMN t_sys_script.update_time; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_script.update_time IS '更新时间';


--
-- Name: COLUMN t_sys_script.create_user; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_script.create_user IS '创建人';


--
-- Name: COLUMN t_sys_script.update_user; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_script.update_user IS '修改人';


--
-- Name: COLUMN t_sys_script.version; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_script.version IS '乐观锁版本号';


--
-- Name: t_sys_script_log; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.t_sys_script_log (
    id bigint NOT NULL,
    script_id bigint,
    script_name character varying(200),
    script_content text NOT NULL,
    transaction_mode character varying(20) NOT NULL,
    execute_status character varying(20) NOT NULL,
    execute_duration integer DEFAULT 0 NOT NULL,
    transaction_result character varying(20) NOT NULL,
    output text,
    error_message text,
    create_name character varying(100),
    create_ip character varying(64),
    create_time timestamp without time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    request_id character varying(36) NOT NULL,
    truncated boolean DEFAULT false NOT NULL
)
PARTITION BY RANGE (create_time);


--
-- Name: TABLE t_sys_script_log; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON TABLE public.t_sys_script_log IS '脚本控制台执行审计（在线分区父表）';


--
-- Name: COLUMN t_sys_script_log.id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_script_log.request_id IS '控制台执行请求标识';
COMMENT ON COLUMN public.t_sys_script_log.truncated IS '展示结果是否截断';

COMMENT ON COLUMN public.t_sys_script_log.id IS 'ID';


--
-- Name: COLUMN t_sys_script_log.script_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_script_log.script_id IS '关联脚本ID';


--
-- Name: COLUMN t_sys_script_log.script_name; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_script_log.script_name IS '脚本名称快照';


--
-- Name: COLUMN t_sys_script_log.script_content; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_script_log.script_content IS '实际执行脚本快照';


--
-- Name: COLUMN t_sys_script_log.transaction_mode; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_script_log.transaction_mode IS '事务模式';


--
-- Name: COLUMN t_sys_script_log.execute_status; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_script_log.execute_status IS '执行状态';


--
-- Name: COLUMN t_sys_script_log.execute_duration; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_script_log.execute_duration IS '执行耗时（毫秒）';


--
-- Name: COLUMN t_sys_script_log.transaction_result; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_script_log.transaction_result IS '事务结果';


--
-- Name: COLUMN t_sys_script_log.output; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_script_log.output IS '截断后的执行输出';


--
-- Name: COLUMN t_sys_script_log.error_message; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_script_log.error_message IS '错误信息';


--
-- Name: COLUMN t_sys_script_log.create_name; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_script_log.create_name IS '执行人';


--
-- Name: COLUMN t_sys_script_log.create_ip; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_script_log.create_ip IS '执行IP';


--
-- Name: COLUMN t_sys_script_log.create_time; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_script_log.create_time IS '执行时间';


--
-- Name: t_sys_script_log_default; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.t_sys_script_log_default (
    id bigint NOT NULL,
    script_id bigint,
    script_name character varying(200),
    script_content text NOT NULL,
    transaction_mode character varying(20) NOT NULL,
    execute_status character varying(20) NOT NULL,
    execute_duration integer DEFAULT 0 NOT NULL,
    transaction_result character varying(20) NOT NULL,
    output text,
    error_message text,
    create_name character varying(100),
    create_ip character varying(64),
    create_time timestamp without time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    request_id character varying(36) NOT NULL,
    truncated boolean DEFAULT false NOT NULL
);


--
-- Name: t_sys_script_log_history; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.t_sys_script_log_history (
    id bigint NOT NULL,
    script_id bigint,
    script_name character varying(200),
    script_content text NOT NULL,
    transaction_mode character varying(20) NOT NULL,
    execute_status character varying(20) NOT NULL,
    execute_duration integer DEFAULT 0 NOT NULL,
    transaction_result character varying(20) NOT NULL,
    output text,
    error_message text,
    create_name character varying(100),
    create_ip character varying(64),
    create_time timestamp without time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    request_id character varying(36) NOT NULL,
    truncated boolean DEFAULT false NOT NULL
)
PARTITION BY RANGE (create_time);


--
-- Name: TABLE t_sys_script_log_history; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON TABLE public.t_sys_script_log_history IS '脚本控制台执行审计（历史分区父表）';


--
-- Name: COLUMN t_sys_script_log_history.id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_script_log_history.request_id IS '控制台执行请求标识';
COMMENT ON COLUMN public.t_sys_script_log_history.truncated IS '展示结果是否截断';

COMMENT ON COLUMN public.t_sys_script_log_history.id IS 'ID';


--
-- Name: COLUMN t_sys_script_log_history.script_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_script_log_history.script_id IS '关联脚本ID';


--
-- Name: COLUMN t_sys_script_log_history.script_name; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_script_log_history.script_name IS '脚本名称快照';


--
-- Name: COLUMN t_sys_script_log_history.script_content; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_script_log_history.script_content IS '实际执行脚本快照';


--
-- Name: COLUMN t_sys_script_log_history.transaction_mode; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_script_log_history.transaction_mode IS '事务模式';


--
-- Name: COLUMN t_sys_script_log_history.execute_status; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_script_log_history.execute_status IS '执行状态';


--
-- Name: COLUMN t_sys_script_log_history.execute_duration; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_script_log_history.execute_duration IS '执行耗时（毫秒）';


--
-- Name: COLUMN t_sys_script_log_history.transaction_result; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_script_log_history.transaction_result IS '事务结果';


--
-- Name: COLUMN t_sys_script_log_history.output; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_script_log_history.output IS '截断后的执行输出';


--
-- Name: COLUMN t_sys_script_log_history.error_message; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_script_log_history.error_message IS '错误信息';


--
-- Name: COLUMN t_sys_script_log_history.create_name; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_script_log_history.create_name IS '执行人';


--
-- Name: COLUMN t_sys_script_log_history.create_ip; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_script_log_history.create_ip IS '执行IP';


--
-- Name: COLUMN t_sys_script_log_history.create_time; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_script_log_history.create_time IS '执行时间';


--
-- Name: t_sys_sql_log; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.t_sys_sql_log (
    id bigint NOT NULL,
    sql_text text NOT NULL,
    execute_duration integer DEFAULT 0 NOT NULL,
    result_type character varying(50) NOT NULL,
    row_count integer DEFAULT 0 NOT NULL,
    error_message text,
    create_name character varying(200),
    create_ip character varying(100),
    remark character varying(500),
    create_user bigint,
    create_time timestamp without time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    update_user bigint,
    update_time timestamp without time zone,
    request_id character varying(36) NOT NULL,
    truncated boolean DEFAULT false NOT NULL,
    returned_rows integer DEFAULT 0 NOT NULL
)
PARTITION BY RANGE (create_time);


--
-- Name: TABLE t_sys_sql_log; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON TABLE public.t_sys_sql_log IS 'SQL执行日志（在线分区父表）';


--
-- Name: COLUMN t_sys_sql_log.id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_sql_log.request_id IS '控制台执行请求标识';
COMMENT ON COLUMN public.t_sys_sql_log.truncated IS '展示结果是否截断';
COMMENT ON COLUMN public.t_sys_sql_log.returned_rows IS '实际展示的结果行数';

COMMENT ON COLUMN public.t_sys_sql_log.id IS 'ID';


--
-- Name: COLUMN t_sys_sql_log.sql_text; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_sql_log.sql_text IS 'SQL语句';


--
-- Name: COLUMN t_sys_sql_log.execute_duration; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_sql_log.execute_duration IS '执行耗时(ms)';


--
-- Name: COLUMN t_sys_sql_log.result_type; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_sql_log.result_type IS '结果类型';


--
-- Name: COLUMN t_sys_sql_log.row_count; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_sql_log.row_count IS '写入影响行数或查询展示行数';


--
-- Name: COLUMN t_sys_sql_log.error_message; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_sql_log.error_message IS '错误信息';


--
-- Name: COLUMN t_sys_sql_log.create_name; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_sql_log.create_name IS '操作人';


--
-- Name: COLUMN t_sys_sql_log.create_ip; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_sql_log.create_ip IS '操作IP';


--
-- Name: COLUMN t_sys_sql_log.remark; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_sql_log.remark IS '备注';


--
-- Name: COLUMN t_sys_sql_log.create_user; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_sql_log.create_user IS '创建人';


--
-- Name: COLUMN t_sys_sql_log.create_time; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_sql_log.create_time IS '创建时间';


--
-- Name: COLUMN t_sys_sql_log.update_user; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_sql_log.update_user IS '修改人';


--
-- Name: COLUMN t_sys_sql_log.update_time; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_sql_log.update_time IS '更新时间';


--
-- Name: t_sys_sql_log_default; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.t_sys_sql_log_default (
    id bigint NOT NULL,
    sql_text text NOT NULL,
    execute_duration integer DEFAULT 0 NOT NULL,
    result_type character varying(50) NOT NULL,
    row_count integer DEFAULT 0 NOT NULL,
    error_message text,
    create_name character varying(200),
    create_ip character varying(100),
    remark character varying(500),
    create_user bigint,
    create_time timestamp without time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    update_user bigint,
    update_time timestamp without time zone,
    request_id character varying(36) NOT NULL,
    truncated boolean DEFAULT false NOT NULL,
    returned_rows integer DEFAULT 0 NOT NULL
);


--
-- Name: t_sys_sql_log_history; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.t_sys_sql_log_history (
    id bigint NOT NULL,
    sql_text text NOT NULL,
    execute_duration integer DEFAULT 0 NOT NULL,
    result_type character varying(50) NOT NULL,
    row_count integer DEFAULT 0 NOT NULL,
    error_message text,
    create_name character varying(200),
    create_ip character varying(100),
    remark character varying(500),
    create_user bigint,
    create_time timestamp without time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    update_user bigint,
    update_time timestamp without time zone,
    request_id character varying(36) NOT NULL,
    truncated boolean DEFAULT false NOT NULL,
    returned_rows integer DEFAULT 0 NOT NULL
)
PARTITION BY RANGE (create_time);


--
-- Name: TABLE t_sys_sql_log_history; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON TABLE public.t_sys_sql_log_history IS 'SQL执行日志（历史分区父表）';


--
-- Name: COLUMN t_sys_sql_log_history.id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_sql_log_history.request_id IS '控制台执行请求标识';
COMMENT ON COLUMN public.t_sys_sql_log_history.truncated IS '展示结果是否截断';
COMMENT ON COLUMN public.t_sys_sql_log_history.returned_rows IS '实际展示的结果行数';

COMMENT ON COLUMN public.t_sys_sql_log_history.id IS 'ID';


--
-- Name: COLUMN t_sys_sql_log_history.sql_text; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_sql_log_history.sql_text IS 'SQL语句';


--
-- Name: COLUMN t_sys_sql_log_history.execute_duration; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_sql_log_history.execute_duration IS '执行耗时(ms)';


--
-- Name: COLUMN t_sys_sql_log_history.result_type; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_sql_log_history.result_type IS '结果类型';


--
-- Name: COLUMN t_sys_sql_log_history.row_count; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_sql_log_history.row_count IS '写入影响行数或查询展示行数';


--
-- Name: COLUMN t_sys_sql_log_history.error_message; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_sql_log_history.error_message IS '错误信息';


--
-- Name: COLUMN t_sys_sql_log_history.create_name; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_sql_log_history.create_name IS '操作人';


--
-- Name: COLUMN t_sys_sql_log_history.create_ip; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_sql_log_history.create_ip IS '操作IP';


--
-- Name: COLUMN t_sys_sql_log_history.remark; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_sql_log_history.remark IS '备注';


--
-- Name: COLUMN t_sys_sql_log_history.create_user; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_sql_log_history.create_user IS '创建人';


--
-- Name: COLUMN t_sys_sql_log_history.create_time; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_sql_log_history.create_time IS '创建时间';


--
-- Name: COLUMN t_sys_sql_log_history.update_user; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_sql_log_history.update_user IS '修改人';


--
-- Name: COLUMN t_sys_sql_log_history.update_time; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_sql_log_history.update_time IS '更新时间';


--
-- Name: t_sys_ui_config; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.t_sys_ui_config (
    id bigint NOT NULL,
    page_title character varying(200),
    login_banner character varying(500),
    login_logo character varying(500),
    system_name character varying(200),
    header_logo character varying(500),
    create_time timestamp without time zone,
    update_time timestamp without time zone,
    create_user bigint,
    update_user bigint,
    version integer DEFAULT 0 NOT NULL,
    login_banner_attachment_id bigint,
    login_logo_attachment_id bigint,
    header_logo_attachment_id bigint,
    watermark_enabled boolean DEFAULT false NOT NULL,
    watermark_content character varying(200),
    watermark_show_name boolean DEFAULT false NOT NULL,
    watermark_show_phone boolean DEFAULT false NOT NULL,
    watermark_show_email boolean DEFAULT false NOT NULL,
    watermark_show_number boolean DEFAULT false NOT NULL,
    watermark_show_root_org boolean DEFAULT false NOT NULL,
    watermark_gap_x smallint DEFAULT 100 NOT NULL,
    watermark_gap_y smallint DEFAULT 100 NOT NULL,
    watermark_font_size smallint DEFAULT 16 NOT NULL,
    CONSTRAINT ck_sys_ui_config_watermark_font_size CHECK (((watermark_font_size >= 12) AND (watermark_font_size <= 32))),
    CONSTRAINT ck_sys_ui_config_watermark_gap_x CHECK (((watermark_gap_x >= 20) AND (watermark_gap_x <= 500))),
    CONSTRAINT ck_sys_ui_config_watermark_gap_y CHECK (((watermark_gap_y >= 20) AND (watermark_gap_y <= 500)))
);


--
-- Name: TABLE t_sys_ui_config; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON TABLE public.t_sys_ui_config IS '界面配置';


--
-- Name: COLUMN t_sys_ui_config.id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_ui_config.id IS 'ID';


--
-- Name: COLUMN t_sys_ui_config.page_title; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_ui_config.page_title IS '页面标题';


--
-- Name: COLUMN t_sys_ui_config.login_banner; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_ui_config.login_banner IS '登录页Banner';


--
-- Name: COLUMN t_sys_ui_config.login_logo; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_ui_config.login_logo IS '登录页Logo';


--
-- Name: COLUMN t_sys_ui_config.system_name; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_ui_config.system_name IS '系统名称';


--
-- Name: COLUMN t_sys_ui_config.header_logo; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_ui_config.header_logo IS '顶部Logo';


--
-- Name: COLUMN t_sys_ui_config.create_time; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_ui_config.create_time IS '创建时间';


--
-- Name: COLUMN t_sys_ui_config.update_time; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_ui_config.update_time IS '更新时间';


--
-- Name: COLUMN t_sys_ui_config.create_user; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_ui_config.create_user IS '创建人';


--
-- Name: COLUMN t_sys_ui_config.update_user; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_ui_config.update_user IS '修改人';


--
-- Name: COLUMN t_sys_ui_config.version; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_ui_config.version IS '乐观锁版本号';


--
-- Name: COLUMN t_sys_ui_config.login_banner_attachment_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_ui_config.login_banner_attachment_id IS '登录页Banner附件ID';


--
-- Name: COLUMN t_sys_ui_config.login_logo_attachment_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_ui_config.login_logo_attachment_id IS '登录页Logo附件ID';


--
-- Name: COLUMN t_sys_ui_config.header_logo_attachment_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_ui_config.header_logo_attachment_id IS '顶部Logo附件ID';


--
-- Name: COLUMN t_sys_ui_config.watermark_enabled; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_ui_config.watermark_enabled IS '是否启用水印';


--
-- Name: COLUMN t_sys_ui_config.watermark_content; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_ui_config.watermark_content IS '水印固定内容';


--
-- Name: COLUMN t_sys_ui_config.watermark_show_name; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_ui_config.watermark_show_name IS '水印是否显示当前用户姓名';


--
-- Name: COLUMN t_sys_ui_config.watermark_show_phone; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_ui_config.watermark_show_phone IS '水印是否显示脱敏手机号';


--
-- Name: COLUMN t_sys_ui_config.watermark_show_email; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_ui_config.watermark_show_email IS '水印是否显示脱敏邮箱';


--
-- Name: COLUMN t_sys_ui_config.watermark_show_number; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_ui_config.watermark_show_number IS '水印是否显示当前用户工号';


--
-- Name: COLUMN t_sys_ui_config.watermark_show_root_org; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_ui_config.watermark_show_root_org IS '水印是否显示当前用户绝对顶层组织名称';


--
-- Name: COLUMN t_sys_ui_config.watermark_gap_x; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_ui_config.watermark_gap_x IS '水印水平间距（像素）';


--
-- Name: COLUMN t_sys_ui_config.watermark_gap_y; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_ui_config.watermark_gap_y IS '水印垂直间距（像素）';


--
-- Name: COLUMN t_sys_ui_config.watermark_font_size; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_ui_config.watermark_font_size IS '水印字体大小（像素）';


--
-- Name: t_sys_user; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.t_sys_user (
    id bigint NOT NULL,
    username character varying(255) NOT NULL,
    password character varying(255) NOT NULL,
    email character varying(255),
    phone character varying(255),
    theme_color character varying(255),
    enabled boolean DEFAULT true NOT NULL,
    create_time timestamp without time zone DEFAULT now(),
    create_user bigint,
    update_time timestamp without time zone DEFAULT now(),
    update_user bigint,
    version integer DEFAULT 0 NOT NULL,
    password_reset boolean DEFAULT true NOT NULL,
    name character varying(255) NOT NULL,
    number character varying(100) NOT NULL,
    gender character varying(10),
    birthday date,
    avatar_attachment_id bigint,
    email_verified_at timestamp without time zone,
    credential_generation bigint DEFAULT 0 NOT NULL,
    CONSTRAINT ck_sys_user_gender CHECK (((gender IS NULL) OR ((gender)::text = ANY ((ARRAY['MALE'::character varying, 'FEMALE'::character varying])::text[])))),
    CONSTRAINT t_sys_user_credential_generation_check CHECK ((credential_generation >= 0))
);


--
-- Name: TABLE t_sys_user; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON TABLE public.t_sys_user IS '用户';


--
-- Name: COLUMN t_sys_user.id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_user.id IS 'ID';


--
-- Name: COLUMN t_sys_user.username; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_user.username IS '用户名';


--
-- Name: COLUMN t_sys_user.password; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_user.password IS '密码';


--
-- Name: COLUMN t_sys_user.email; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_user.email IS '邮箱';


--
-- Name: COLUMN t_sys_user.phone; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_user.phone IS '手机号';


--
-- Name: COLUMN t_sys_user.theme_color; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_user.theme_color IS '主题色';


--
-- Name: COLUMN t_sys_user.enabled; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_user.enabled IS '启用状态';


--
-- Name: COLUMN t_sys_user.create_time; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_user.create_time IS '创建时间';


--
-- Name: COLUMN t_sys_user.create_user; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_user.create_user IS '创建人';


--
-- Name: COLUMN t_sys_user.update_time; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_user.update_time IS '更新时间';


--
-- Name: COLUMN t_sys_user.update_user; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_user.update_user IS '修改人';


--
-- Name: COLUMN t_sys_user.version; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_user.version IS '乐观锁版本号';


--
-- Name: COLUMN t_sys_user.password_reset; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_user.password_reset IS '是否必须修改密码';


--
-- Name: COLUMN t_sys_user.name; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_user.name IS '姓名';


--
-- Name: COLUMN t_sys_user.number; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_user.number IS '工号';


--
-- Name: COLUMN t_sys_user.gender; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_user.gender IS '性别';


--
-- Name: COLUMN t_sys_user.birthday; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_user.birthday IS '生日';


--
-- Name: COLUMN t_sys_user.avatar_attachment_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_user.avatar_attachment_id IS '头像附件ID';


--
-- Name: COLUMN t_sys_user.email_verified_at; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_user.email_verified_at IS '邮箱验证时间';


--
-- Name: COLUMN t_sys_user.credential_generation; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_user.credential_generation IS '凭据安全代际，安全字段变化后旧验证码和会话失效';


--
-- Name: t_sys_user_app_pin; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.t_sys_user_app_pin (
    id bigint NOT NULL,
    user_id bigint NOT NULL,
    app_id bigint,
    seq integer NOT NULL,
    create_time timestamp without time zone NOT NULL,
    create_user bigint,
    update_time timestamp without time zone,
    update_user bigint,
    builtin_key character varying(30),
    CONSTRAINT ck_user_app_pin_target CHECK ((((app_id IS NOT NULL) AND (builtin_key IS NULL)) OR ((app_id IS NULL) AND (builtin_key IS NOT NULL) AND ((builtin_key)::text = 'builtin:inbox'::text))))
);


--
-- Name: TABLE t_sys_user_app_pin; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON TABLE public.t_sys_user_app_pin IS '用户固定应用';


--
-- Name: COLUMN t_sys_user_app_pin.id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_user_app_pin.id IS 'ID';


--
-- Name: COLUMN t_sys_user_app_pin.user_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_user_app_pin.user_id IS '用户ID';


--
-- Name: COLUMN t_sys_user_app_pin.app_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_user_app_pin.app_id IS '应用ID';


--
-- Name: COLUMN t_sys_user_app_pin.seq; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_user_app_pin.seq IS '排序号';


--
-- Name: COLUMN t_sys_user_app_pin.create_time; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_user_app_pin.create_time IS '创建时间';


--
-- Name: COLUMN t_sys_user_app_pin.create_user; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_user_app_pin.create_user IS '创建人';


--
-- Name: COLUMN t_sys_user_app_pin.update_time; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_user_app_pin.update_time IS '更新时间';


--
-- Name: COLUMN t_sys_user_app_pin.update_user; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_user_app_pin.update_user IS '修改人';


--
-- Name: COLUMN t_sys_user_app_pin.builtin_key; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_user_app_pin.builtin_key IS '内置全局页签键，仅支持消息中心';


--
-- Name: t_sys_user_assignment; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.t_sys_user_assignment (
    id bigint NOT NULL,
    user_id bigint NOT NULL,
    org_id bigint NOT NULL,
    "position" character varying(200) NOT NULL,
    is_org_leader boolean DEFAULT false NOT NULL,
    is_primary boolean DEFAULT false NOT NULL,
    create_time timestamp without time zone DEFAULT now(),
    create_user bigint,
    update_time timestamp without time zone DEFAULT now(),
    update_user bigint
);


--
-- Name: TABLE t_sys_user_assignment; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON TABLE public.t_sys_user_assignment IS '用户部门任职';


--
-- Name: COLUMN t_sys_user_assignment.id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_user_assignment.id IS 'ID';


--
-- Name: COLUMN t_sys_user_assignment.user_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_user_assignment.user_id IS '用户ID';


--
-- Name: COLUMN t_sys_user_assignment.org_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_user_assignment.org_id IS '组织ID';


--
-- Name: COLUMN t_sys_user_assignment."position"; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_user_assignment."position" IS '职位';


--
-- Name: COLUMN t_sys_user_assignment.is_org_leader; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_user_assignment.is_org_leader IS '是否为部门负责人';


--
-- Name: COLUMN t_sys_user_assignment.is_primary; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_user_assignment.is_primary IS '是否为主职';


--
-- Name: COLUMN t_sys_user_assignment.create_time; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_user_assignment.create_time IS '创建时间';


--
-- Name: COLUMN t_sys_user_assignment.create_user; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_user_assignment.create_user IS '创建人';


--
-- Name: COLUMN t_sys_user_assignment.update_time; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_user_assignment.update_time IS '更新时间';


--
-- Name: COLUMN t_sys_user_assignment.update_user; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_user_assignment.update_user IS '修改人';


--
-- Name: t_sys_user_home_quick_launch; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.t_sys_user_home_quick_launch (
    id bigint NOT NULL,
    user_id bigint NOT NULL,
    scope_type character varying(16) NOT NULL,
    app_id bigint,
    menu_id bigint NOT NULL,
    seq integer NOT NULL,
    create_time timestamp without time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    update_time timestamp without time zone,
    create_user bigint,
    update_user bigint,
    CONSTRAINT ck_sys_user_home_quick_launch_scope CHECK (((((scope_type)::text = 'SYSTEM'::text) AND (app_id IS NULL)) OR (((scope_type)::text = 'APPLICATION'::text) AND (app_id IS NOT NULL))))
);


--
-- Name: TABLE t_sys_user_home_quick_launch; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON TABLE public.t_sys_user_home_quick_launch IS '用户首页快速发起配置';


--
-- Name: COLUMN t_sys_user_home_quick_launch.id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_user_home_quick_launch.id IS 'ID';


--
-- Name: COLUMN t_sys_user_home_quick_launch.user_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_user_home_quick_launch.user_id IS '用户ID';


--
-- Name: COLUMN t_sys_user_home_quick_launch.scope_type; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_user_home_quick_launch.scope_type IS '首页范围：SYSTEM、APPLICATION';


--
-- Name: COLUMN t_sys_user_home_quick_launch.app_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_user_home_quick_launch.app_id IS '应用ID，系统首页为空';


--
-- Name: COLUMN t_sys_user_home_quick_launch.menu_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_user_home_quick_launch.menu_id IS '菜单ID';


--
-- Name: COLUMN t_sys_user_home_quick_launch.seq; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_user_home_quick_launch.seq IS '排序号';


--
-- Name: COLUMN t_sys_user_home_quick_launch.create_time; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_user_home_quick_launch.create_time IS '创建时间';


--
-- Name: COLUMN t_sys_user_home_quick_launch.update_time; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_user_home_quick_launch.update_time IS '更新时间';


--
-- Name: COLUMN t_sys_user_home_quick_launch.create_user; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_user_home_quick_launch.create_user IS '创建人';


--
-- Name: COLUMN t_sys_user_home_quick_launch.update_user; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_user_home_quick_launch.update_user IS '修改人';


--
-- Name: t_sys_user_role; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.t_sys_user_role (
    id bigint NOT NULL,
    user_id bigint NOT NULL,
    org_id bigint NOT NULL,
    role_id bigint NOT NULL,
    create_time timestamp without time zone,
    update_time timestamp without time zone,
    create_user bigint,
    update_user bigint
);


--
-- Name: TABLE t_sys_user_role; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON TABLE public.t_sys_user_role IS '用户在组织下的角色';


--
-- Name: COLUMN t_sys_user_role.id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_user_role.id IS 'ID';


--
-- Name: COLUMN t_sys_user_role.user_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_user_role.user_id IS '用户ID';


--
-- Name: COLUMN t_sys_user_role.org_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_user_role.org_id IS '组织ID';


--
-- Name: COLUMN t_sys_user_role.role_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_user_role.role_id IS '角色ID';


--
-- Name: COLUMN t_sys_user_role.create_time; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_user_role.create_time IS '创建时间';


--
-- Name: COLUMN t_sys_user_role.update_time; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_user_role.update_time IS '更新时间';


--
-- Name: COLUMN t_sys_user_role.create_user; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_user_role.create_user IS '创建人';


--
-- Name: COLUMN t_sys_user_role.update_user; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.t_sys_user_role.update_user IS '修改人';


--
-- Name: t_sys_inbox_recipient_default; Type: TABLE ATTACH; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_inbox_recipient ATTACH PARTITION public.t_sys_inbox_recipient_default DEFAULT;


--
-- Name: t_sys_job_log_default; Type: TABLE ATTACH; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_job_log ATTACH PARTITION public.t_sys_job_log_default DEFAULT;


--
-- Name: t_sys_login_log_default; Type: TABLE ATTACH; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_login_log ATTACH PARTITION public.t_sys_login_log_default DEFAULT;


--
-- Name: t_sys_openapi_invocation_log_default; Type: TABLE ATTACH; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_openapi_invocation_log ATTACH PARTITION public.t_sys_openapi_invocation_log_default DEFAULT;


--
-- Name: t_sys_operate_log_default; Type: TABLE ATTACH; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_operate_log ATTACH PARTITION public.t_sys_operate_log_default DEFAULT;


--
-- Name: t_sys_script_log_default; Type: TABLE ATTACH; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_script_log ATTACH PARTITION public.t_sys_script_log_default DEFAULT;


--
-- Name: t_sys_sql_log_default; Type: TABLE ATTACH; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_sql_log ATTACH PARTITION public.t_sys_sql_log_default DEFAULT;


--
-- Name: t_sys_attachment_config pk_sys_attachment_config; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_attachment_config
    ADD CONSTRAINT pk_sys_attachment_config PRIMARY KEY (id);


--
-- Name: t_sys_email_account pk_sys_email_account; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_email_account
    ADD CONSTRAINT pk_sys_email_account PRIMARY KEY (id);


--
-- Name: t_sys_email_attempt pk_sys_email_attempt; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_email_attempt
    ADD CONSTRAINT pk_sys_email_attempt PRIMARY KEY (id);


--
-- Name: t_sys_email_task pk_sys_email_task; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_email_task
    ADD CONSTRAINT pk_sys_email_task PRIMARY KEY (id);


--
-- Name: t_sys_job_log pk_sys_job_log; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_job_log
    ADD CONSTRAINT pk_sys_job_log PRIMARY KEY (start_time, id);


--
-- Name: t_sys_job_log_history pk_sys_job_log_history; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_job_log_history
    ADD CONSTRAINT pk_sys_job_log_history PRIMARY KEY (start_time, id);


--
-- Name: t_sys_login_log pk_sys_login_log; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_login_log
    ADD CONSTRAINT pk_sys_login_log PRIMARY KEY (create_time, id);


--
-- Name: t_sys_login_log_history pk_sys_login_log_history; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_login_log_history
    ADD CONSTRAINT pk_sys_login_log_history PRIMARY KEY (create_time, id);


--
-- Name: t_sys_number_counter pk_sys_number_counter; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_number_counter
    ADD CONSTRAINT pk_sys_number_counter PRIMARY KEY (rule_key, scope_key, period_key);


--
-- Name: t_sys_number_reference pk_sys_number_reference; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_number_reference
    ADD CONSTRAINT pk_sys_number_reference PRIMARY KEY (id);


--
-- Name: t_sys_number_rule pk_sys_number_rule; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_number_rule
    ADD CONSTRAINT pk_sys_number_rule PRIMARY KEY (id);


--
-- Name: t_sys_number_rule_segment pk_sys_number_rule_segment; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_number_rule_segment
    ADD CONSTRAINT pk_sys_number_rule_segment PRIMARY KEY (id);


--
-- Name: t_sys_openapi_invocation_log pk_sys_openapi_invocation_log; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_openapi_invocation_log
    ADD CONSTRAINT pk_sys_openapi_invocation_log PRIMARY KEY (request_time, id);


--
-- Name: t_sys_operate_log pk_sys_operate_log; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_operate_log
    ADD CONSTRAINT pk_sys_operate_log PRIMARY KEY (create_time, id);


--
-- Name: t_sys_operate_log_history pk_sys_operate_log_history; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_operate_log_history
    ADD CONSTRAINT pk_sys_operate_log_history PRIMARY KEY (create_time, id);


--
-- Name: t_sys_script_log pk_sys_script_log; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_script_log
    ADD CONSTRAINT pk_sys_script_log PRIMARY KEY (create_time, id);


--
-- Name: t_sys_script_log_history pk_sys_script_log_history; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_script_log_history
    ADD CONSTRAINT pk_sys_script_log_history PRIMARY KEY (create_time, id);


--
-- Name: t_sys_sql_log pk_sys_sql_log; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_sql_log
    ADD CONSTRAINT pk_sys_sql_log PRIMARY KEY (create_time, id);


--
-- Name: t_sys_sql_log_history pk_sys_sql_log_history; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_sql_log_history
    ADD CONSTRAINT pk_sys_sql_log_history PRIMARY KEY (create_time, id);


--
-- Name: t_sys_user_app_pin pk_sys_user_app_pin; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_user_app_pin
    ADD CONSTRAINT pk_sys_user_app_pin PRIMARY KEY (id);


--
-- Name: t_sys_user_assignment pk_sys_user_assignment; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_user_assignment
    ADD CONSTRAINT pk_sys_user_assignment PRIMARY KEY (id);


--
-- Name: t_sys_user_home_quick_launch pk_sys_user_home_quick_launch; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_user_home_quick_launch
    ADD CONSTRAINT pk_sys_user_home_quick_launch PRIMARY KEY (id);


--
-- Name: qrtz_blob_triggers qrtz_blob_triggers_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.qrtz_blob_triggers
    ADD CONSTRAINT qrtz_blob_triggers_pkey PRIMARY KEY (sched_name, trigger_name, trigger_group);


--
-- Name: qrtz_calendars qrtz_calendars_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.qrtz_calendars
    ADD CONSTRAINT qrtz_calendars_pkey PRIMARY KEY (sched_name, calendar_name);


--
-- Name: qrtz_cron_triggers qrtz_cron_triggers_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.qrtz_cron_triggers
    ADD CONSTRAINT qrtz_cron_triggers_pkey PRIMARY KEY (sched_name, trigger_name, trigger_group);


--
-- Name: qrtz_fired_triggers qrtz_fired_triggers_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.qrtz_fired_triggers
    ADD CONSTRAINT qrtz_fired_triggers_pkey PRIMARY KEY (sched_name, entry_id);


--
-- Name: qrtz_job_details qrtz_job_details_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.qrtz_job_details
    ADD CONSTRAINT qrtz_job_details_pkey PRIMARY KEY (sched_name, job_name, job_group);


--
-- Name: qrtz_locks qrtz_locks_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.qrtz_locks
    ADD CONSTRAINT qrtz_locks_pkey PRIMARY KEY (sched_name, lock_name);


--
-- Name: qrtz_paused_trigger_grps qrtz_paused_trigger_grps_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.qrtz_paused_trigger_grps
    ADD CONSTRAINT qrtz_paused_trigger_grps_pkey PRIMARY KEY (sched_name, trigger_group);


--
-- Name: qrtz_scheduler_state qrtz_scheduler_state_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.qrtz_scheduler_state
    ADD CONSTRAINT qrtz_scheduler_state_pkey PRIMARY KEY (sched_name, instance_name);


--
-- Name: qrtz_simple_triggers qrtz_simple_triggers_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.qrtz_simple_triggers
    ADD CONSTRAINT qrtz_simple_triggers_pkey PRIMARY KEY (sched_name, trigger_name, trigger_group);


--
-- Name: qrtz_simprop_triggers qrtz_simprop_triggers_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.qrtz_simprop_triggers
    ADD CONSTRAINT qrtz_simprop_triggers_pkey PRIMARY KEY (sched_name, trigger_name, trigger_group);


--
-- Name: qrtz_triggers qrtz_triggers_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.qrtz_triggers
    ADD CONSTRAINT qrtz_triggers_pkey PRIMARY KEY (sched_name, trigger_name, trigger_group);


--
-- Name: t_sys_app t_sys_app_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_app
    ADD CONSTRAINT t_sys_app_pkey PRIMARY KEY (id);


--
-- Name: t_sys_attachment t_sys_attachment_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_attachment
    ADD CONSTRAINT t_sys_attachment_pkey PRIMARY KEY (id);


--
-- Name: t_sys_basic_data_item t_sys_basic_data_entry_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_basic_data_item
    ADD CONSTRAINT t_sys_basic_data_entry_pkey PRIMARY KEY (id);


--
-- Name: t_sys_basic_data_category t_sys_basic_data_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_basic_data_category
    ADD CONSTRAINT t_sys_basic_data_pkey PRIMARY KEY (id);


--
-- Name: t_sys_biz_attachment t_sys_biz_attachment_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_biz_attachment
    ADD CONSTRAINT t_sys_biz_attachment_pkey PRIMARY KEY (id);


--
-- Name: t_sys_domain t_sys_domain_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_domain
    ADD CONSTRAINT t_sys_domain_pkey PRIMARY KEY (id);


--
-- Name: t_sys_feature t_sys_feature_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_feature
    ADD CONSTRAINT t_sys_feature_pkey PRIMARY KEY (id);


--
-- Name: t_sys_feature_data_object t_sys_feature_data_object_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_feature_data_object
    ADD CONSTRAINT t_sys_feature_data_object_pkey PRIMARY KEY (id);


--
-- Name: t_sys_file_artifact t_sys_file_artifact_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_file_artifact
    ADD CONSTRAINT t_sys_file_artifact_pkey PRIMARY KEY (id);


--
-- Name: t_sys_file_config t_sys_file_config_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_file_config
    ADD CONSTRAINT t_sys_file_config_pkey PRIMARY KEY (id);


--
-- Name: t_sys_inbox_message t_sys_inbox_message_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_inbox_message
    ADD CONSTRAINT t_sys_inbox_message_pkey PRIMARY KEY (id);


--
-- Name: t_sys_inbox_recipient t_sys_inbox_recipient_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_inbox_recipient
    ADD CONSTRAINT t_sys_inbox_recipient_pkey PRIMARY KEY (received_time, message_id, user_id);


--
-- Name: t_sys_inbox_recipient_default t_sys_inbox_recipient_default_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_inbox_recipient_default
    ADD CONSTRAINT t_sys_inbox_recipient_default_pkey PRIMARY KEY (received_time, message_id, user_id);


--
-- Name: t_sys_job_log_default t_sys_job_log_default_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_job_log_default
    ADD CONSTRAINT t_sys_job_log_default_pkey PRIMARY KEY (start_time, id);


--
-- Name: t_sys_job t_sys_job_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_job
    ADD CONSTRAINT t_sys_job_pkey PRIMARY KEY (id);


--
-- Name: t_sys_login_log_default t_sys_login_log_default_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_login_log_default
    ADD CONSTRAINT t_sys_login_log_default_pkey PRIMARY KEY (create_time, id);


--
-- Name: t_sys_menu t_sys_menu_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_menu
    ADD CONSTRAINT t_sys_menu_pkey PRIMARY KEY (id);


--
-- Name: t_sys_monitor_alert_incident t_sys_monitor_alert_incident_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_monitor_alert_incident
    ADD CONSTRAINT t_sys_monitor_alert_incident_pkey PRIMARY KEY (id);


--
-- Name: t_sys_monitor_alert_notification t_sys_monitor_alert_notification_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_monitor_alert_notification
    ADD CONSTRAINT t_sys_monitor_alert_notification_pkey PRIMARY KEY (id);


--
-- Name: t_sys_monitor_alert_rule t_sys_monitor_alert_rule_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_monitor_alert_rule
    ADD CONSTRAINT t_sys_monitor_alert_rule_pkey PRIMARY KEY (id);


--
-- Name: t_sys_monitor_alert_rule_recipient t_sys_monitor_alert_rule_recipient_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_monitor_alert_rule_recipient
    ADD CONSTRAINT t_sys_monitor_alert_rule_recipient_pkey PRIMARY KEY (id);


--
-- Name: t_sys_monitor_host_history t_sys_monitor_host_history_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_monitor_host_history
    ADD CONSTRAINT t_sys_monitor_host_history_pkey PRIMARY KEY (id);


--
-- Name: t_sys_monitor_host t_sys_monitor_host_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_monitor_host
    ADD CONSTRAINT t_sys_monitor_host_pkey PRIMARY KEY (id);


--
-- Name: t_sys_monitor_instance_history t_sys_monitor_instance_history_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_monitor_instance_history
    ADD CONSTRAINT t_sys_monitor_instance_history_pkey PRIMARY KEY (id);


--
-- Name: t_sys_monitor_instance t_sys_monitor_instance_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_monitor_instance
    ADD CONSTRAINT t_sys_monitor_instance_pkey PRIMARY KEY (id);


--
-- Name: t_sys_openapi_application t_sys_openapi_application_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_openapi_application
    ADD CONSTRAINT t_sys_openapi_application_pkey PRIMARY KEY (id);


--
-- Name: t_sys_openapi_credential t_sys_openapi_credential_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_openapi_credential
    ADD CONSTRAINT t_sys_openapi_credential_pkey PRIMARY KEY (id);


--
-- Name: t_sys_openapi_grant t_sys_openapi_grant_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_openapi_grant
    ADD CONSTRAINT t_sys_openapi_grant_pkey PRIMARY KEY (id);


--
-- Name: t_sys_openapi_invocation_log_default t_sys_openapi_invocation_log_default_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_openapi_invocation_log_default
    ADD CONSTRAINT t_sys_openapi_invocation_log_default_pkey PRIMARY KEY (request_time, id);


--
-- Name: t_sys_openapi_release t_sys_openapi_release_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_openapi_release
    ADD CONSTRAINT t_sys_openapi_release_pkey PRIMARY KEY (id);


--
-- Name: t_sys_operate_log_default t_sys_operate_log_default_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_operate_log_default
    ADD CONSTRAINT t_sys_operate_log_default_pkey PRIMARY KEY (create_time, id);


--
-- Name: t_sys_org t_sys_org_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_org
    ADD CONSTRAINT t_sys_org_pkey PRIMARY KEY (id);


--
-- Name: t_sys_param t_sys_param_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_param
    ADD CONSTRAINT t_sys_param_pkey PRIMARY KEY (id);


--
-- Name: t_sys_permission t_sys_permission_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_permission
    ADD CONSTRAINT t_sys_permission_pkey PRIMARY KEY (id);


--
-- Name: t_sys_role_data_scope_org t_sys_role_data_scope_org_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_role_data_scope_org
    ADD CONSTRAINT t_sys_role_data_scope_org_pkey PRIMARY KEY (id);


--
-- Name: t_sys_role_data_scope t_sys_role_data_scope_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_role_data_scope
    ADD CONSTRAINT t_sys_role_data_scope_pkey PRIMARY KEY (id);


--
-- Name: t_sys_role_perms t_sys_role_perms_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_role_perms
    ADD CONSTRAINT t_sys_role_perms_pkey PRIMARY KEY (id);


--
-- Name: t_sys_role t_sys_role_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_role
    ADD CONSTRAINT t_sys_role_pkey PRIMARY KEY (id);


--
-- Name: t_sys_script_log_default t_sys_script_log_default_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_script_log_default
    ADD CONSTRAINT t_sys_script_log_default_pkey PRIMARY KEY (create_time, id);


--
-- Name: t_sys_script t_sys_script_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_script
    ADD CONSTRAINT t_sys_script_pkey PRIMARY KEY (id);


--
-- Name: t_sys_sql_log_default t_sys_sql_log_default_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_sql_log_default
    ADD CONSTRAINT t_sys_sql_log_default_pkey PRIMARY KEY (create_time, id);


--
-- Name: t_sys_ui_config t_sys_ui_config_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_ui_config
    ADD CONSTRAINT t_sys_ui_config_pkey PRIMARY KEY (id);


--
-- Name: t_sys_user t_sys_user_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_user
    ADD CONSTRAINT t_sys_user_pkey PRIMARY KEY (id);


--
-- Name: t_sys_user_role t_sys_user_role_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_user_role
    ADD CONSTRAINT t_sys_user_role_pkey PRIMARY KEY (id);


--
-- Name: t_sys_basic_data_category uk_basic_data_category_number; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_basic_data_category
    ADD CONSTRAINT uk_basic_data_category_number UNIQUE (number);


--
-- Name: t_sys_role_data_scope_org uk_role_data_scope_org; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_role_data_scope_org
    ADD CONSTRAINT uk_role_data_scope_org UNIQUE (scope_rule_id, org_id);


--
-- Name: t_sys_role_data_scope uk_role_data_scope_rule; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_role_data_scope
    ADD CONSTRAINT uk_role_data_scope_rule UNIQUE NULLS NOT DISTINCT (role_id, resource_type, action);


--
-- Name: t_sys_app uk_sys_app_number; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_app
    ADD CONSTRAINT uk_sys_app_number UNIQUE (number);


--
-- Name: t_sys_domain uk_sys_domain_number; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_domain
    ADD CONSTRAINT uk_sys_domain_number UNIQUE (number);


--
-- Name: t_sys_email_account uk_sys_email_account_number; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_email_account
    ADD CONSTRAINT uk_sys_email_account_number UNIQUE (number);


--
-- Name: t_sys_email_attempt uk_sys_email_attempt_no; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_email_attempt
    ADD CONSTRAINT uk_sys_email_attempt_no UNIQUE (task_id, attempt_no);


--
-- Name: t_sys_email_task uk_sys_email_task_idempotency; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_email_task
    ADD CONSTRAINT uk_sys_email_task_idempotency UNIQUE (idempotency_key);


--
-- Name: t_sys_feature uk_sys_feature_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_feature
    ADD CONSTRAINT uk_sys_feature_key UNIQUE (feature_key);


--
-- Name: t_sys_feature_data_object uk_sys_feature_data_object; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_feature_data_object
    ADD CONSTRAINT uk_sys_feature_data_object UNIQUE (feature_id, schema_name, object_name);


--
-- Name: t_sys_file_artifact uk_sys_file_artifact_object_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_file_artifact
    ADD CONSTRAINT uk_sys_file_artifact_object_key UNIQUE (object_key);


--
-- Name: t_sys_menu uk_sys_menu_app_number; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_menu
    ADD CONSTRAINT uk_sys_menu_app_number UNIQUE (app_id, number);


--
-- Name: t_sys_number_reference uk_sys_number_reference_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_number_reference
    ADD CONSTRAINT uk_sys_number_reference_key UNIQUE (reference_key);


--
-- Name: t_sys_number_rule uk_sys_number_rule_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_number_rule
    ADD CONSTRAINT uk_sys_number_rule_key UNIQUE (rule_key);


--
-- Name: t_sys_number_rule_segment uk_sys_number_rule_segment_sort; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_number_rule_segment
    ADD CONSTRAINT uk_sys_number_rule_segment_sort UNIQUE (rule_key, sort);


--
-- Name: t_sys_openapi_application uk_sys_openapi_application_number; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_openapi_application
    ADD CONSTRAINT uk_sys_openapi_application_number UNIQUE (number);


--
-- Name: t_sys_openapi_credential uk_sys_openapi_credential_key_id; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_openapi_credential
    ADD CONSTRAINT uk_sys_openapi_credential_key_id UNIQUE (key_id);


--
-- Name: t_sys_openapi_grant uk_sys_openapi_grant; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_openapi_grant
    ADD CONSTRAINT uk_sys_openapi_grant UNIQUE (application_id, operation_key);


--
-- Name: t_sys_openapi_release uk_sys_openapi_release_number_version; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_openapi_release
    ADD CONSTRAINT uk_sys_openapi_release_number_version UNIQUE (api_number, api_version);


--
-- Name: t_sys_openapi_release uk_sys_openapi_release_operation; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_openapi_release
    ADD CONSTRAINT uk_sys_openapi_release_operation UNIQUE (operation_key);


--
-- Name: t_sys_openapi_release uk_sys_openapi_release_route; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_openapi_release
    ADD CONSTRAINT uk_sys_openapi_release_route UNIQUE (http_method, path);


--
-- Name: t_sys_role_perms uk_sys_rp_role_perm; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_role_perms
    ADD CONSTRAINT uk_sys_rp_role_perm UNIQUE (role_id, permission_id);


--
-- Name: t_sys_script uk_sys_script_number; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_script
    ADD CONSTRAINT uk_sys_script_number UNIQUE (number);


--
-- Name: t_sys_user_role uk_sys_ur_user_org_role; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_user_role
    ADD CONSTRAINT uk_sys_ur_user_org_role UNIQUE (user_id, org_id, role_id);


--
-- Name: t_sys_user_app_pin uk_sys_user_app_pin; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_user_app_pin
    ADD CONSTRAINT uk_sys_user_app_pin UNIQUE (user_id, app_id);


--
-- Name: t_sys_user_assignment uk_sys_user_assignment_user_org; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_user_assignment
    ADD CONSTRAINT uk_sys_user_assignment_user_org UNIQUE (user_id, org_id);


--
-- Name: t_sys_user_home_quick_launch uk_sys_user_home_quick_launch; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_user_home_quick_launch
    ADD CONSTRAINT uk_sys_user_home_quick_launch UNIQUE NULLS NOT DISTINCT (user_id, scope_type, app_id, menu_id);


--
-- Name: t_sys_user uk_sys_user_username; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_user
    ADD CONSTRAINT uk_sys_user_username UNIQUE (username);


--
-- Name: idx_basic_data_category_domain_id; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_basic_data_category_domain_id ON public.t_sys_basic_data_category USING btree (domain_id);


--
-- Name: idx_basic_data_category_number_rule; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_basic_data_category_number_rule ON public.t_sys_basic_data_category USING btree (number_rule_key);


--
-- Name: idx_basic_data_item_category_id; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_basic_data_item_category_id ON public.t_sys_basic_data_item USING btree (category_id);


--
-- Name: idx_basic_data_item_parent_id; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_basic_data_item_parent_id ON public.t_sys_basic_data_item USING btree (parent_id);


--
-- Name: idx_biz_attachment_att; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_biz_attachment_att ON public.t_sys_biz_attachment USING btree (attachment_id);


--
-- Name: idx_biz_attachment_biz; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_biz_attachment_biz ON public.t_sys_biz_attachment USING btree (biz_type, biz_id);


--
-- Name: idx_qrtz_ft_inst_job_req_rcvry; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_qrtz_ft_inst_job_req_rcvry ON public.qrtz_fired_triggers USING btree (sched_name, instance_name, requests_recovery);


--
-- Name: idx_qrtz_ft_j_g; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_qrtz_ft_j_g ON public.qrtz_fired_triggers USING btree (sched_name, job_name, job_group);


--
-- Name: idx_qrtz_ft_jg; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_qrtz_ft_jg ON public.qrtz_fired_triggers USING btree (sched_name, job_group);


--
-- Name: idx_qrtz_ft_t_g; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_qrtz_ft_t_g ON public.qrtz_fired_triggers USING btree (sched_name, trigger_name, trigger_group);


--
-- Name: idx_qrtz_ft_tg; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_qrtz_ft_tg ON public.qrtz_fired_triggers USING btree (sched_name, trigger_group);


--
-- Name: idx_qrtz_ft_trig_inst_name; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_qrtz_ft_trig_inst_name ON public.qrtz_fired_triggers USING btree (sched_name, instance_name);


--
-- Name: idx_qrtz_j_grp; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_qrtz_j_grp ON public.qrtz_job_details USING btree (sched_name, job_group);


--
-- Name: idx_qrtz_j_req_recovery; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_qrtz_j_req_recovery ON public.qrtz_job_details USING btree (sched_name, requests_recovery);


--
-- Name: idx_qrtz_t_c; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_qrtz_t_c ON public.qrtz_triggers USING btree (sched_name, calendar_name);


--
-- Name: idx_qrtz_t_g; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_qrtz_t_g ON public.qrtz_triggers USING btree (sched_name, trigger_group);


--
-- Name: idx_qrtz_t_j; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_qrtz_t_j ON public.qrtz_triggers USING btree (sched_name, job_name, job_group);


--
-- Name: idx_qrtz_t_jg; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_qrtz_t_jg ON public.qrtz_triggers USING btree (sched_name, job_group);


--
-- Name: idx_qrtz_t_n_g_state; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_qrtz_t_n_g_state ON public.qrtz_triggers USING btree (sched_name, trigger_group, trigger_state);


--
-- Name: idx_qrtz_t_n_state; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_qrtz_t_n_state ON public.qrtz_triggers USING btree (sched_name, trigger_name, trigger_group, trigger_state);


--
-- Name: idx_qrtz_t_next_fire_time; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_qrtz_t_next_fire_time ON public.qrtz_triggers USING btree (sched_name, next_fire_time);


--
-- Name: idx_qrtz_t_nft_misfire; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_qrtz_t_nft_misfire ON public.qrtz_triggers USING btree (sched_name, misfire_instr, next_fire_time);


--
-- Name: idx_qrtz_t_nft_st; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_qrtz_t_nft_st ON public.qrtz_triggers USING btree (sched_name, trigger_state, next_fire_time);


--
-- Name: idx_qrtz_t_nft_st_misfire; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_qrtz_t_nft_st_misfire ON public.qrtz_triggers USING btree (sched_name, misfire_instr, next_fire_time, trigger_state);


--
-- Name: idx_qrtz_t_nft_st_misfire_grp; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_qrtz_t_nft_st_misfire_grp ON public.qrtz_triggers USING btree (sched_name, misfire_instr, next_fire_time, trigger_group, trigger_state);


--
-- Name: idx_qrtz_t_state; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_qrtz_t_state ON public.qrtz_triggers USING btree (sched_name, trigger_state);


--
-- Name: idx_role_data_scope_org_org; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_role_data_scope_org_org ON public.t_sys_role_data_scope_org USING btree (org_id);


--
-- Name: idx_role_data_scope_role; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_role_data_scope_role ON public.t_sys_role_data_scope USING btree (role_id);


--
-- Name: idx_sys_app_domain; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_sys_app_domain ON public.t_sys_app USING btree (domain_id);


--
-- Name: idx_sys_app_num; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_sys_app_num ON public.t_sys_app USING btree (number);


--
-- Name: idx_sys_attachment_cleanup; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_sys_attachment_cleanup ON public.t_sys_attachment USING btree (status, expires_at);


--
-- Name: idx_sys_domain_num; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_sys_domain_num ON public.t_sys_domain USING btree (number);


--
-- Name: idx_sys_email_task_account; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_sys_email_task_account ON public.t_sys_email_task USING btree (account_id, create_time DESC);


--
-- Name: idx_sys_email_task_dispatch; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_sys_email_task_dispatch ON public.t_sys_email_task USING btree (status, next_attempt_time, create_time);

-- 无账号条件的记录浏览、按入队顺序领取、重发链路与过期回收分别使用匹配的索引。
CREATE INDEX idx_sys_email_task_timeline ON public.t_sys_email_task (create_time DESC, id DESC);
CREATE INDEX idx_sys_email_task_ready ON public.t_sys_email_task (create_time, id) WHERE status IN ('PENDING', 'RETRY_WAIT');
CREATE INDEX idx_sys_email_task_source ON public.t_sys_email_task (source_task_id, create_time DESC, id DESC) WHERE source_task_id IS NOT NULL;
CREATE INDEX idx_sys_email_task_expiry ON public.t_sys_email_task (valid_until, id) WHERE valid_until IS NOT NULL AND status IN ('PENDING', 'RETRY_WAIT');
CREATE INDEX idx_sys_email_task_completed ON public.t_sys_email_task (completed_time, status) WHERE completed_time IS NOT NULL;


--
-- Name: idx_sys_feature_app; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_sys_feature_app ON public.t_sys_feature USING btree (app_id);


--
-- Name: idx_sys_feature_data_object_feature; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_sys_feature_data_object_feature ON public.t_sys_feature_data_object USING btree (feature_id, seq, id);


--
-- Name: idx_sys_file_artifact_cleanup; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_sys_file_artifact_cleanup ON public.t_sys_file_artifact USING btree (status, expires_at);


--
-- Name: idx_sys_file_artifact_owner; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_sys_file_artifact_owner ON public.t_sys_file_artifact USING btree (owner_user_id, create_time DESC);


--
-- Name: idx_sys_inbox_message_admin_list; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_sys_inbox_message_admin_list ON public.t_sys_inbox_message USING btree (create_time DESC, id DESC);


--
-- Name: idx_sys_inbox_message_dispatch; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_sys_inbox_message_dispatch ON public.t_sys_inbox_message USING btree (status, claimed_time, create_time) WHERE ((status)::text = ANY ((ARRAY['PENDING'::character varying, 'PUBLISHING'::character varying])::text[]));


--
-- Name: idx_sys_inbox_recipient_timeline; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_sys_inbox_recipient_timeline ON ONLY public.t_sys_inbox_recipient USING btree (user_id, received_time DESC, message_id DESC) INCLUDE (read_status, read_time);


--
-- Name: idx_sys_inbox_recipient_unread; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_sys_inbox_recipient_unread ON ONLY public.t_sys_inbox_recipient USING btree (user_id, received_time DESC, message_id DESC) WHERE (read_status = false);


--
-- Name: idx_sys_job_log_fire_instance_id; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_sys_job_log_fire_instance_id ON ONLY public.t_sys_job_log USING btree (fire_instance_id);


--
-- Name: idx_sys_job_log_history_id; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_sys_job_log_history_id ON ONLY public.t_sys_job_log_history USING btree (id);


--
-- Name: idx_sys_job_log_history_trace_id; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_sys_job_log_history_trace_id ON ONLY public.t_sys_job_log_history USING btree (trace_id);


--
-- Name: idx_sys_job_log_id; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_sys_job_log_id ON ONLY public.t_sys_job_log USING btree (id);


--
-- Name: idx_sys_job_log_job_start; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_sys_job_log_job_start ON ONLY public.t_sys_job_log USING btree (job_id, start_time DESC, id DESC);


--
-- Name: idx_sys_job_log_status_start; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_sys_job_log_status_start ON ONLY public.t_sys_job_log USING btree (status, start_time DESC, id DESC);


--
-- Name: idx_sys_job_log_trace_id; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_sys_job_log_trace_id ON ONLY public.t_sys_job_log USING btree (trace_id);


--
-- Name: idx_sys_job_mutex_key; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_sys_job_mutex_key ON public.t_sys_job USING btree (mutex_key) WHERE (mutex_key IS NOT NULL);




--
-- Name: idx_sys_job_number; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX idx_sys_job_number ON public.t_sys_job USING btree (number);


--
-- Name: idx_sys_login_log_history_id; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_sys_login_log_history_id ON ONLY public.t_sys_login_log_history USING btree (id);


--
-- Name: idx_sys_login_log_history_trace_id; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_sys_login_log_history_trace_id ON ONLY public.t_sys_login_log_history USING btree (trace_id);


--
-- Name: idx_sys_login_log_id; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_sys_login_log_id ON ONLY public.t_sys_login_log USING btree (id);


--
-- Name: idx_sys_login_log_name_time; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_sys_login_log_name_time ON ONLY public.t_sys_login_log USING btree (username, create_time DESC);


--
-- Name: idx_sys_login_log_result_time; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_sys_login_log_result_time ON ONLY public.t_sys_login_log USING btree (success, event_type, create_time DESC, id DESC);


--
-- Name: idx_sys_login_log_trace_id; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_sys_login_log_trace_id ON ONLY public.t_sys_login_log USING btree (trace_id);


--
-- Name: idx_sys_login_log_user_time; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_sys_login_log_user_time ON ONLY public.t_sys_login_log USING btree (user_id, create_time DESC);


--
-- Name: idx_sys_menu_app; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_sys_menu_app ON public.t_sys_menu USING btree (app_id);


--
-- Name: idx_sys_menu_feature; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_sys_menu_feature ON public.t_sys_menu USING btree (feature_id);


--
-- Name: idx_sys_menu_perm; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_sys_menu_perm ON public.t_sys_menu USING btree (permission_id);


--
-- Name: idx_sys_monitor_alert_incident_scope; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_sys_monitor_alert_incident_started ON public.t_sys_monitor_alert_incident USING btree (started_at DESC, id DESC);

CREATE INDEX idx_sys_monitor_alert_incident_scope ON public.t_sys_monitor_alert_incident USING btree (scope_type, scope_id, started_at DESC);


--
-- Name: idx_sys_monitor_alert_incident_status_time; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_sys_monitor_alert_incident_status_time ON public.t_sys_monitor_alert_incident USING btree (status, last_evaluated_at DESC);


--
-- Name: idx_sys_monitor_alert_notification_dispatch; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_sys_monitor_alert_notification_dispatch ON public.t_sys_monitor_alert_notification USING btree (status, next_attempt_time);


--
-- Name: idx_sys_monitor_host_history_time; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_sys_monitor_host_history_time ON public.t_sys_monitor_host_history USING btree (host_id, sample_time DESC);


--
-- Name: idx_sys_monitor_instance_history_time; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_sys_monitor_instance_history_time ON public.t_sys_monitor_instance_history USING btree (instance_id, sample_time DESC);


--
-- Name: idx_sys_monitor_instance_host; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_sys_monitor_instance_host ON public.t_sys_monitor_instance USING btree (host_id);


--
-- Name: idx_sys_monitor_instance_lifecycle; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_sys_monitor_instance_lifecycle ON public.t_sys_monitor_instance USING btree (lifecycle, host_id);


--
-- Name: idx_sys_number_rule_reference; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_sys_number_rule_reference ON public.t_sys_number_rule USING btree (reference_key);


--
-- Name: idx_sys_openapi_credential_app; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_sys_openapi_credential_app ON public.t_sys_openapi_credential USING btree (application_id);


--
-- Name: idx_sys_openapi_grant_operation; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_sys_openapi_grant_operation ON public.t_sys_openapi_grant USING btree (operation_key, application_id);


--
-- Name: idx_sys_openapi_log_app_time; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_sys_openapi_log_app_time ON ONLY public.t_sys_openapi_invocation_log USING btree (application_id, request_time DESC, id DESC);


--
-- Name: idx_sys_openapi_log_operation_time; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_sys_openapi_log_operation_time ON ONLY public.t_sys_openapi_invocation_log USING btree (operation_key, request_time DESC, id DESC);

-- 完整标识搜索以 OR 连接请求 ID 和链路 ID。分别在父表建索引，覆盖现有月分区、默认分区及后续新增分区。
CREATE INDEX idx_sys_openapi_log_request_id ON public.t_sys_openapi_invocation_log (request_id);
CREATE INDEX idx_sys_openapi_log_trace_id ON public.t_sys_openapi_invocation_log (trace_id);


--
-- Name: idx_sys_operate_log_history_id; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_sys_operate_log_history_id ON ONLY public.t_sys_operate_log_history USING btree (id);


--
-- Name: idx_sys_operate_log_history_trace_id; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_sys_operate_log_history_trace_id ON ONLY public.t_sys_operate_log_history USING btree (trace_id);


--
-- Name: idx_sys_operate_log_id; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_sys_operate_log_id ON ONLY public.t_sys_operate_log USING btree (id);


--
-- Name: idx_sys_operate_log_result_time; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_sys_operate_log_result_time ON ONLY public.t_sys_operate_log USING btree (success, create_time DESC, id DESC);


--
-- Name: idx_sys_operate_log_trace_id; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_sys_operate_log_trace_id ON ONLY public.t_sys_operate_log USING btree (trace_id);


--
-- Name: idx_sys_operate_log_user_time; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_sys_operate_log_user_time ON ONLY public.t_sys_operate_log USING btree (user_id, create_time DESC);


--
-- Name: idx_sys_org_parent; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_sys_org_parent ON public.t_sys_org USING btree (parent_id);


--
-- Name: idx_sys_org_parent_sort; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_sys_org_parent_sort ON public.t_sys_org USING btree (parent_id, sort, number);


--
-- Name: idx_sys_param_feature_id; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_sys_param_feature_id ON public.t_sys_param USING btree (feature_id);


--
-- Name: idx_sys_param_number; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX idx_sys_param_number ON public.t_sys_param USING btree (number);


--
-- Name: idx_sys_perm_number; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX idx_sys_perm_number ON public.t_sys_permission USING btree (number);


--
-- Name: idx_sys_permission_app; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_sys_permission_app ON public.t_sys_permission USING btree (app_id);


--
-- Name: idx_sys_permission_feature; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_sys_permission_feature ON public.t_sys_permission USING btree (feature_id);


--
-- Name: idx_sys_role_number; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX idx_sys_role_number ON public.t_sys_role USING btree (number);


--
-- Name: idx_sys_rp_perm; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_sys_rp_perm ON public.t_sys_role_perms USING btree (permission_id);


--
-- Name: idx_sys_rp_role; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_sys_rp_role ON public.t_sys_role_perms USING btree (role_id);


--
-- Name: idx_sys_script_log_history_id; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_sys_script_log_history_id ON ONLY public.t_sys_script_log_history USING btree (id DESC);


--
-- Name: idx_sys_script_log_id; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_sys_script_log_request_id ON public.t_sys_script_log USING btree (request_id);

CREATE INDEX idx_sys_script_log_id ON ONLY public.t_sys_script_log USING btree (id DESC);


--
-- Name: idx_sys_script_log_status_time; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_sys_script_log_status_time ON ONLY public.t_sys_script_log USING btree (execute_status, transaction_mode, create_time DESC, id DESC);


--
-- Name: idx_sys_sql_log_history_id; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_sys_sql_log_history_id ON ONLY public.t_sys_sql_log_history USING btree (id DESC);


--
-- Name: idx_sys_sql_log_id; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_sys_sql_log_request_id ON public.t_sys_sql_log USING btree (request_id);

CREATE INDEX idx_sys_sql_log_id ON ONLY public.t_sys_sql_log USING btree (id DESC);


--
-- Name: idx_sys_sql_log_result_time; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_sys_sql_log_result_time ON ONLY public.t_sys_sql_log USING btree (result_type, create_time DESC, id DESC);


--
-- Name: idx_sys_ur_org; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_sys_ur_org ON public.t_sys_user_role USING btree (org_id);

CREATE INDEX idx_sys_ur_role_user_org ON public.t_sys_user_role (role_id, user_id, org_id);


--
-- Name: idx_sys_ur_user; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_sys_ur_user ON public.t_sys_user_role USING btree (user_id);


--
-- Name: idx_sys_user_app_pin_user_seq; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_sys_user_app_pin_user_seq ON public.t_sys_user_app_pin USING btree (user_id, seq, id);


--
-- Name: idx_sys_user_assignment_org_user; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_sys_user_assignment_org_user ON public.t_sys_user_assignment USING btree (org_id, user_id);


--
-- Name: idx_sys_user_home_quick_launch_scope_seq; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_sys_user_home_quick_launch_scope_seq ON public.t_sys_user_home_quick_launch USING btree (user_id, scope_type, app_id, seq, id);


--
-- Name: idx_sys_user_username; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_sys_user_username ON public.t_sys_user USING btree (username);


--
-- Name: t_sys_inbox_recipient_default_user_id_received_time_messag_idx1; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX t_sys_inbox_recipient_default_user_id_received_time_messag_idx1 ON public.t_sys_inbox_recipient_default USING btree (user_id, received_time DESC, message_id DESC) WHERE (read_status = false);


--
-- Name: t_sys_inbox_recipient_default_user_id_received_time_message_idx; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX t_sys_inbox_recipient_default_user_id_received_time_message_idx ON public.t_sys_inbox_recipient_default USING btree (user_id, received_time DESC, message_id DESC) INCLUDE (read_status, read_time);


--
-- Name: t_sys_job_log_default_fire_instance_id_idx; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX t_sys_job_log_default_fire_instance_id_idx ON public.t_sys_job_log_default USING btree (fire_instance_id);


--
-- Name: t_sys_job_log_default_id_idx; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX t_sys_job_log_default_id_idx ON public.t_sys_job_log_default USING btree (id);


--
-- Name: t_sys_job_log_default_job_id_start_time_id_idx; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX t_sys_job_log_default_job_id_start_time_id_idx ON public.t_sys_job_log_default USING btree (job_id, start_time DESC, id DESC);


--
-- Name: t_sys_job_log_default_status_start_time_id_idx; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX t_sys_job_log_default_status_start_time_id_idx ON public.t_sys_job_log_default USING btree (status, start_time DESC, id DESC);


--
-- Name: t_sys_job_log_default_trace_id_idx; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX t_sys_job_log_default_trace_id_idx ON public.t_sys_job_log_default USING btree (trace_id);


--
-- Name: t_sys_login_log_default_id_idx; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX t_sys_login_log_default_id_idx ON public.t_sys_login_log_default USING btree (id);


--
-- Name: t_sys_login_log_default_success_event_type_create_time_id_idx; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX t_sys_login_log_default_success_event_type_create_time_id_idx ON public.t_sys_login_log_default USING btree (success, event_type, create_time DESC, id DESC);


--
-- Name: t_sys_login_log_default_trace_id_idx; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX t_sys_login_log_default_trace_id_idx ON public.t_sys_login_log_default USING btree (trace_id);


--
-- Name: t_sys_login_log_default_user_id_create_time_idx; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX t_sys_login_log_default_user_id_create_time_idx ON public.t_sys_login_log_default USING btree (user_id, create_time DESC);


--
-- Name: t_sys_login_log_default_username_create_time_idx; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX t_sys_login_log_default_username_create_time_idx ON public.t_sys_login_log_default USING btree (username, create_time DESC);


--
-- Name: t_sys_openapi_invocation_log_application_id_request_time__idx48; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX t_sys_openapi_invocation_log_application_id_request_time__idx48 ON public.t_sys_openapi_invocation_log_default USING btree (application_id, request_time DESC, id DESC);


--
-- Name: t_sys_openapi_invocation_log_operation_key_request_time_i_idx48; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX t_sys_openapi_invocation_log_operation_key_request_time_i_idx48 ON public.t_sys_openapi_invocation_log_default USING btree (operation_key, request_time DESC, id DESC);


--
-- Name: t_sys_operate_log_default_id_idx; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX t_sys_operate_log_default_id_idx ON public.t_sys_operate_log_default USING btree (id);


--
-- Name: t_sys_operate_log_default_success_create_time_id_idx; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX t_sys_operate_log_default_success_create_time_id_idx ON public.t_sys_operate_log_default USING btree (success, create_time DESC, id DESC);


--
-- Name: t_sys_operate_log_default_trace_id_idx; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX t_sys_operate_log_default_trace_id_idx ON public.t_sys_operate_log_default USING btree (trace_id);


--
-- Name: t_sys_operate_log_default_user_id_create_time_idx; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX t_sys_operate_log_default_user_id_create_time_idx ON public.t_sys_operate_log_default USING btree (user_id, create_time DESC);


--
-- Name: t_sys_script_log_default_execute_status_transaction_mode_cr_idx; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX t_sys_script_log_default_execute_status_transaction_mode_cr_idx ON public.t_sys_script_log_default USING btree (execute_status, transaction_mode, create_time DESC, id DESC);


--
-- Name: t_sys_script_log_default_id_idx; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX t_sys_script_log_default_id_idx ON public.t_sys_script_log_default USING btree (id DESC);


--
-- Name: t_sys_sql_log_default_id_idx; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX t_sys_sql_log_default_id_idx ON public.t_sys_sql_log_default USING btree (id DESC);


--
-- Name: t_sys_sql_log_default_result_type_create_time_id_idx; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX t_sys_sql_log_default_result_type_create_time_id_idx ON public.t_sys_sql_log_default USING btree (result_type, create_time DESC, id DESC);


--
-- Name: uk_basic_data_item_category_number; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX uk_basic_data_item_category_number ON public.t_sys_basic_data_item USING btree (category_id, number);


--
-- Name: uk_sys_attachment_object_key; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX uk_sys_attachment_object_key ON public.t_sys_attachment USING btree (object_key);


--
-- Name: uk_sys_email_account_default; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX uk_sys_email_account_default ON public.t_sys_email_account USING btree (default_account) WHERE default_account;


--
-- Name: uk_sys_file_config_singleton; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX uk_sys_file_config_singleton ON public.t_sys_file_config USING btree ((true));


--
-- Name: uk_sys_inbox_message_scene_idempotency; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX uk_sys_inbox_message_scene_idempotency ON public.t_sys_inbox_message USING btree (scene_key, idempotency_key);


--
-- Name: uk_sys_monitor_alert_incident_active; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX uk_sys_monitor_alert_incident_active ON public.t_sys_monitor_alert_incident USING btree (rule_id, scope_type, scope_id) WHERE ((status)::text = ANY ((ARRAY['PENDING'::character varying, 'FIRING'::character varying])::text[]));


--
-- Name: uk_sys_monitor_alert_incident_cycle; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX uk_sys_monitor_alert_incident_cycle ON public.t_sys_monitor_alert_incident USING btree (rule_id, scope_type, scope_id, cycle_key);


--
-- Name: uk_sys_monitor_alert_notification_sequence; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX uk_sys_monitor_alert_notification_sequence ON public.t_sys_monitor_alert_notification USING btree (incident_id, notification_type, sequence_no);


--
-- Name: uk_sys_monitor_alert_recipient; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX uk_sys_monitor_alert_recipient ON public.t_sys_monitor_alert_rule_recipient USING btree (rule_id, user_id);


--
-- Name: uk_sys_monitor_alert_rule_code; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX uk_sys_monitor_alert_rule_code ON public.t_sys_monitor_alert_rule USING btree (rule_code);


--
-- Name: uk_sys_monitor_host_history_bucket; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX uk_sys_monitor_host_history_bucket ON public.t_sys_monitor_host_history USING btree (host_id, sample_bucket);


--
-- Name: uk_sys_monitor_host_host_id; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX uk_sys_monitor_host_host_id ON public.t_sys_monitor_host USING btree (host_id);


--
-- Name: uk_sys_monitor_instance_history_bucket; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX uk_sys_monitor_instance_history_bucket ON public.t_sys_monitor_instance_history USING btree (instance_id, sample_bucket);


--
-- Name: uk_sys_monitor_instance_instance_id; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX uk_sys_monitor_instance_instance_id ON public.t_sys_monitor_instance USING btree (instance_id);


--
-- Name: uk_sys_org_number; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX uk_sys_org_number ON public.t_sys_org USING btree (number);


--
-- Name: uk_sys_param_number; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX uk_sys_param_number ON public.t_sys_param USING btree (number);


--
-- Name: uk_sys_ui_config_singleton; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX uk_sys_ui_config_singleton ON public.t_sys_ui_config USING btree ((true));


--
-- Name: uk_sys_user_assignment_primary; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX uk_sys_user_assignment_primary ON public.t_sys_user_assignment USING btree (user_id) WHERE is_primary;


--
-- Name: uk_sys_user_email_normalized; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX uk_sys_user_email_normalized ON public.t_sys_user USING btree (lower(btrim((email)::text))) WHERE (NULLIF(btrim((email)::text), ''::text) IS NOT NULL);


--
-- Name: uk_sys_user_number; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX uk_sys_user_number ON public.t_sys_user USING btree (number);


--
-- Name: uk_sys_user_phone_normalized; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX uk_sys_user_phone_normalized ON public.t_sys_user USING btree (btrim((phone)::text)) WHERE (NULLIF(btrim((phone)::text), ''::text) IS NOT NULL);


--
-- Name: uk_user_app_pin_builtin; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX uk_user_app_pin_builtin ON public.t_sys_user_app_pin USING btree (user_id, builtin_key) WHERE (builtin_key IS NOT NULL);


--
-- Name: t_sys_inbox_recipient_default_pkey; Type: INDEX ATTACH; Schema: public; Owner: -
--

ALTER INDEX public.t_sys_inbox_recipient_pkey ATTACH PARTITION public.t_sys_inbox_recipient_default_pkey;


--
-- Name: t_sys_inbox_recipient_default_user_id_received_time_messag_idx1; Type: INDEX ATTACH; Schema: public; Owner: -
--

ALTER INDEX public.idx_sys_inbox_recipient_unread ATTACH PARTITION public.t_sys_inbox_recipient_default_user_id_received_time_messag_idx1;

-- 普通 CREATE INDEX 同时覆盖已挂载的默认分区，后续月分区继承相同索引。
CREATE INDEX idx_sys_inbox_recipient_unread_category ON public.t_sys_inbox_recipient (user_id, audience_type, expire_time) INCLUDE (received_time) WHERE NOT read_status;
CREATE INDEX idx_sys_inbox_broadcast_status ON public.t_sys_inbox_message (status, publish_time) WHERE scene_key = 'admin.broadcast' AND audience_type = 'ALL_ENABLED_USERS';


--
-- Name: t_sys_inbox_recipient_default_user_id_received_time_message_idx; Type: INDEX ATTACH; Schema: public; Owner: -
--

ALTER INDEX public.idx_sys_inbox_recipient_timeline ATTACH PARTITION public.t_sys_inbox_recipient_default_user_id_received_time_message_idx;


--
-- Name: t_sys_job_log_default_fire_instance_id_idx; Type: INDEX ATTACH; Schema: public; Owner: -
--

ALTER INDEX public.idx_sys_job_log_fire_instance_id ATTACH PARTITION public.t_sys_job_log_default_fire_instance_id_idx;


--
-- Name: t_sys_job_log_default_id_idx; Type: INDEX ATTACH; Schema: public; Owner: -
--

ALTER INDEX public.idx_sys_job_log_id ATTACH PARTITION public.t_sys_job_log_default_id_idx;


--
-- Name: t_sys_job_log_default_job_id_start_time_id_idx; Type: INDEX ATTACH; Schema: public; Owner: -
--

ALTER INDEX public.idx_sys_job_log_job_start ATTACH PARTITION public.t_sys_job_log_default_job_id_start_time_id_idx;


--
-- Name: t_sys_job_log_default_pkey; Type: INDEX ATTACH; Schema: public; Owner: -
--

ALTER INDEX public.pk_sys_job_log ATTACH PARTITION public.t_sys_job_log_default_pkey;


--
-- Name: t_sys_job_log_default_status_start_time_id_idx; Type: INDEX ATTACH; Schema: public; Owner: -
--

ALTER INDEX public.idx_sys_job_log_status_start ATTACH PARTITION public.t_sys_job_log_default_status_start_time_id_idx;


--
-- Name: t_sys_job_log_default_trace_id_idx; Type: INDEX ATTACH; Schema: public; Owner: -
--

ALTER INDEX public.idx_sys_job_log_trace_id ATTACH PARTITION public.t_sys_job_log_default_trace_id_idx;


--
-- Name: t_sys_login_log_default_id_idx; Type: INDEX ATTACH; Schema: public; Owner: -
--

ALTER INDEX public.idx_sys_login_log_id ATTACH PARTITION public.t_sys_login_log_default_id_idx;


--
-- Name: t_sys_login_log_default_pkey; Type: INDEX ATTACH; Schema: public; Owner: -
--

ALTER INDEX public.pk_sys_login_log ATTACH PARTITION public.t_sys_login_log_default_pkey;


--
-- Name: t_sys_login_log_default_success_event_type_create_time_id_idx; Type: INDEX ATTACH; Schema: public; Owner: -
--

ALTER INDEX public.idx_sys_login_log_result_time ATTACH PARTITION public.t_sys_login_log_default_success_event_type_create_time_id_idx;


--
-- Name: t_sys_login_log_default_trace_id_idx; Type: INDEX ATTACH; Schema: public; Owner: -
--

ALTER INDEX public.idx_sys_login_log_trace_id ATTACH PARTITION public.t_sys_login_log_default_trace_id_idx;


--
-- Name: t_sys_login_log_default_user_id_create_time_idx; Type: INDEX ATTACH; Schema: public; Owner: -
--

ALTER INDEX public.idx_sys_login_log_user_time ATTACH PARTITION public.t_sys_login_log_default_user_id_create_time_idx;


--
-- Name: t_sys_login_log_default_username_create_time_idx; Type: INDEX ATTACH; Schema: public; Owner: -
--

ALTER INDEX public.idx_sys_login_log_name_time ATTACH PARTITION public.t_sys_login_log_default_username_create_time_idx;


--
-- Name: t_sys_openapi_invocation_log_application_id_request_time__idx48; Type: INDEX ATTACH; Schema: public; Owner: -
--

ALTER INDEX public.idx_sys_openapi_log_app_time ATTACH PARTITION public.t_sys_openapi_invocation_log_application_id_request_time__idx48;


--
-- Name: t_sys_openapi_invocation_log_default_pkey; Type: INDEX ATTACH; Schema: public; Owner: -
--

ALTER INDEX public.pk_sys_openapi_invocation_log ATTACH PARTITION public.t_sys_openapi_invocation_log_default_pkey;


--
-- Name: t_sys_openapi_invocation_log_operation_key_request_time_i_idx48; Type: INDEX ATTACH; Schema: public; Owner: -
--

ALTER INDEX public.idx_sys_openapi_log_operation_time ATTACH PARTITION public.t_sys_openapi_invocation_log_operation_key_request_time_i_idx48;


--
-- Name: t_sys_operate_log_default_id_idx; Type: INDEX ATTACH; Schema: public; Owner: -
--

ALTER INDEX public.idx_sys_operate_log_id ATTACH PARTITION public.t_sys_operate_log_default_id_idx;


--
-- Name: t_sys_operate_log_default_pkey; Type: INDEX ATTACH; Schema: public; Owner: -
--

ALTER INDEX public.pk_sys_operate_log ATTACH PARTITION public.t_sys_operate_log_default_pkey;


--
-- Name: t_sys_operate_log_default_success_create_time_id_idx; Type: INDEX ATTACH; Schema: public; Owner: -
--

ALTER INDEX public.idx_sys_operate_log_result_time ATTACH PARTITION public.t_sys_operate_log_default_success_create_time_id_idx;


--
-- Name: t_sys_operate_log_default_trace_id_idx; Type: INDEX ATTACH; Schema: public; Owner: -
--

ALTER INDEX public.idx_sys_operate_log_trace_id ATTACH PARTITION public.t_sys_operate_log_default_trace_id_idx;


--
-- Name: t_sys_operate_log_default_user_id_create_time_idx; Type: INDEX ATTACH; Schema: public; Owner: -
--

ALTER INDEX public.idx_sys_operate_log_user_time ATTACH PARTITION public.t_sys_operate_log_default_user_id_create_time_idx;


--
-- Name: t_sys_script_log_default_execute_status_transaction_mode_cr_idx; Type: INDEX ATTACH; Schema: public; Owner: -
--

ALTER INDEX public.idx_sys_script_log_status_time ATTACH PARTITION public.t_sys_script_log_default_execute_status_transaction_mode_cr_idx;


--
-- Name: t_sys_script_log_default_id_idx; Type: INDEX ATTACH; Schema: public; Owner: -
--

ALTER INDEX public.idx_sys_script_log_id ATTACH PARTITION public.t_sys_script_log_default_id_idx;


--
-- Name: t_sys_script_log_default_pkey; Type: INDEX ATTACH; Schema: public; Owner: -
--

ALTER INDEX public.pk_sys_script_log ATTACH PARTITION public.t_sys_script_log_default_pkey;


--
-- Name: t_sys_sql_log_default_id_idx; Type: INDEX ATTACH; Schema: public; Owner: -
--

ALTER INDEX public.idx_sys_sql_log_id ATTACH PARTITION public.t_sys_sql_log_default_id_idx;


--
-- Name: t_sys_sql_log_default_pkey; Type: INDEX ATTACH; Schema: public; Owner: -
--

ALTER INDEX public.pk_sys_sql_log ATTACH PARTITION public.t_sys_sql_log_default_pkey;


--
-- Name: t_sys_sql_log_default_result_type_create_time_id_idx; Type: INDEX ATTACH; Schema: public; Owner: -
--

ALTER INDEX public.idx_sys_sql_log_result_time ATTACH PARTITION public.t_sys_sql_log_default_result_type_create_time_id_idx;


--
-- Name: t_sys_user trg_user_credential_generation; Type: TRIGGER; Schema: public; Owner: -
--

CREATE TRIGGER trg_user_credential_generation BEFORE UPDATE ON public.t_sys_user FOR EACH ROW EXECUTE FUNCTION public.advance_user_credential_generation();


--
-- Name: t_sys_basic_data_category fk_basic_data_category_domain; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_basic_data_category
    ADD CONSTRAINT fk_basic_data_category_domain FOREIGN KEY (domain_id) REFERENCES public.t_sys_domain(id);


--
-- Name: t_sys_basic_data_category fk_basic_data_category_number_rule; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_basic_data_category
    ADD CONSTRAINT fk_basic_data_category_number_rule FOREIGN KEY (number_rule_key) REFERENCES public.t_sys_number_rule(rule_key);


--
-- Name: t_sys_basic_data_item fk_basic_data_item_category; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_basic_data_item
    ADD CONSTRAINT fk_basic_data_item_category FOREIGN KEY (category_id) REFERENCES public.t_sys_basic_data_category(id);


--
-- Name: t_sys_basic_data_item fk_basic_data_item_parent; Type: FK CONSTRAINT; Schema: public; Owner: -
--



--
-- Name: t_sys_monitor_alert_incident fk_monitor_alert_incident_rule; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_monitor_alert_incident
    ADD CONSTRAINT fk_monitor_alert_incident_rule FOREIGN KEY (rule_id) REFERENCES public.t_sys_monitor_alert_rule(id);

ALTER TABLE ONLY public.t_sys_monitor_alert_observation
    ADD CONSTRAINT fk_monitor_alert_observation_rule FOREIGN KEY (rule_id) REFERENCES public.t_sys_monitor_alert_rule(id);


--
-- Name: t_sys_monitor_alert_notification fk_monitor_alert_notification_incident; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_monitor_alert_notification
    ADD CONSTRAINT fk_monitor_alert_notification_incident FOREIGN KEY (incident_id) REFERENCES public.t_sys_monitor_alert_incident(id);


--
-- Name: t_sys_monitor_alert_rule_recipient fk_monitor_alert_recipient_rule; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_monitor_alert_rule_recipient
    ADD CONSTRAINT fk_monitor_alert_recipient_rule FOREIGN KEY (rule_id) REFERENCES public.t_sys_monitor_alert_rule(id);


--
-- Name: t_sys_monitor_alert_rule_recipient fk_monitor_alert_recipient_user; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_monitor_alert_rule_recipient
    ADD CONSTRAINT fk_monitor_alert_recipient_user FOREIGN KEY (user_id) REFERENCES public.t_sys_user(id);


--
-- Name: t_sys_app fk_sys_app_domain; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_app
    ADD CONSTRAINT fk_sys_app_domain FOREIGN KEY (domain_id) REFERENCES public.t_sys_domain(id);


--
-- Name: t_sys_email_attempt fk_sys_email_attempt_task; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_email_attempt
    ADD CONSTRAINT fk_sys_email_attempt_task FOREIGN KEY (task_id) REFERENCES public.t_sys_email_task(id);


--
-- Name: t_sys_email_task fk_sys_email_task_account; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_email_task
    ADD CONSTRAINT fk_sys_email_task_account FOREIGN KEY (account_id) REFERENCES public.t_sys_email_account(id);


--
-- Name: t_sys_email_task fk_sys_email_task_source; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_email_task
    ADD CONSTRAINT fk_sys_email_task_source FOREIGN KEY (source_task_id) REFERENCES public.t_sys_email_task(id);


--
-- Name: t_sys_feature fk_sys_feature_app; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_feature
    ADD CONSTRAINT fk_sys_feature_app FOREIGN KEY (app_id) REFERENCES public.t_sys_app(id);


--
-- Name: t_sys_feature_data_object fk_sys_feature_data_object_feature; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_feature_data_object
    ADD CONSTRAINT fk_sys_feature_data_object_feature FOREIGN KEY (feature_id) REFERENCES public.t_sys_feature(id);


--
-- Name: t_sys_inbox_recipient fk_sys_inbox_recipient_message; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE public.t_sys_inbox_recipient
    ADD CONSTRAINT fk_sys_inbox_recipient_message FOREIGN KEY (message_id) REFERENCES public.t_sys_inbox_message(id);


--
-- Name: t_sys_menu fk_sys_menu_app; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_menu
    ADD CONSTRAINT fk_sys_menu_app FOREIGN KEY (app_id) REFERENCES public.t_sys_app(id);


--
-- Name: t_sys_menu fk_sys_menu_feature; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_menu
    ADD CONSTRAINT fk_sys_menu_feature FOREIGN KEY (feature_id) REFERENCES public.t_sys_feature(id);


--
-- Name: t_sys_menu fk_sys_menu_perm; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_menu
    ADD CONSTRAINT fk_sys_menu_perm FOREIGN KEY (permission_id) REFERENCES public.t_sys_permission(id);


--
-- Name: t_sys_number_counter fk_sys_number_counter_rule; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_number_counter
    ADD CONSTRAINT fk_sys_number_counter_rule FOREIGN KEY (rule_key) REFERENCES public.t_sys_number_rule(rule_key);


--
-- Name: t_sys_number_reference fk_sys_number_reference_default_rule; Type: FK CONSTRAINT; Schema: public; Owner: -
--



--
-- Name: t_sys_number_reference fk_sys_number_reference_feature; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_number_reference
    ADD CONSTRAINT fk_sys_number_reference_feature FOREIGN KEY (feature_id) REFERENCES public.t_sys_feature(id);


--
-- Name: t_sys_number_rule fk_sys_number_rule_reference; Type: FK CONSTRAINT; Schema: public; Owner: -
--



--
-- Name: t_sys_number_rule_segment fk_sys_number_rule_segment_rule; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_number_rule_segment
    ADD CONSTRAINT fk_sys_number_rule_segment_rule FOREIGN KEY (rule_key) REFERENCES public.t_sys_number_rule(rule_key);


--
-- Name: t_sys_openapi_application fk_sys_openapi_application_org; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_openapi_application
    ADD CONSTRAINT fk_sys_openapi_application_org FOREIGN KEY (proxy_org_id) REFERENCES public.t_sys_org(id);


--
-- Name: t_sys_openapi_application fk_sys_openapi_application_user; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_openapi_application
    ADD CONSTRAINT fk_sys_openapi_application_user FOREIGN KEY (proxy_user_id) REFERENCES public.t_sys_user(id);


--
-- Name: t_sys_openapi_credential fk_sys_openapi_credential_app; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_openapi_credential
    ADD CONSTRAINT fk_sys_openapi_credential_app FOREIGN KEY (application_id) REFERENCES public.t_sys_openapi_application(id);


--
-- Name: t_sys_openapi_grant fk_sys_openapi_grant_app; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_openapi_grant
    ADD CONSTRAINT fk_sys_openapi_grant_app FOREIGN KEY (application_id) REFERENCES public.t_sys_openapi_application(id);


--
-- Name: t_sys_openapi_grant fk_sys_openapi_grant_operation; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_openapi_grant
    ADD CONSTRAINT fk_sys_openapi_grant_operation FOREIGN KEY (operation_key) REFERENCES public.t_sys_openapi_release(operation_key);


--
-- Name: t_sys_org fk_sys_org_parent; Type: FK CONSTRAINT; Schema: public; Owner: -
--



--
-- Name: t_sys_param fk_sys_param_feature; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_param
    ADD CONSTRAINT fk_sys_param_feature FOREIGN KEY (feature_id) REFERENCES public.t_sys_feature(id);


--
-- Name: t_sys_permission fk_sys_permission_app; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_permission
    ADD CONSTRAINT fk_sys_permission_app FOREIGN KEY (app_id) REFERENCES public.t_sys_app(id);


--
-- Name: t_sys_permission fk_sys_permission_feature; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_permission
    ADD CONSTRAINT fk_sys_permission_feature FOREIGN KEY (feature_id) REFERENCES public.t_sys_feature(id);


--
-- Name: t_sys_role_perms fk_sys_rp_perm; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_role_perms
    ADD CONSTRAINT fk_sys_rp_perm FOREIGN KEY (permission_id) REFERENCES public.t_sys_permission(id);


--
-- Name: t_sys_role_perms fk_sys_rp_role; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_role_perms
    ADD CONSTRAINT fk_sys_rp_role FOREIGN KEY (role_id) REFERENCES public.t_sys_role(id);


--
-- Name: t_sys_user_role fk_sys_ur_org; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_user_role
    ADD CONSTRAINT fk_sys_ur_org FOREIGN KEY (org_id) REFERENCES public.t_sys_org(id);


--
-- Name: t_sys_user_role fk_sys_ur_role; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_user_role
    ADD CONSTRAINT fk_sys_ur_role FOREIGN KEY (role_id) REFERENCES public.t_sys_role(id);


--
-- Name: t_sys_user_role fk_sys_ur_user; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_user_role
    ADD CONSTRAINT fk_sys_ur_user FOREIGN KEY (user_id) REFERENCES public.t_sys_user(id);


--
-- Name: t_sys_user_app_pin fk_sys_user_app_pin_app; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_user_app_pin
    ADD CONSTRAINT fk_sys_user_app_pin_app FOREIGN KEY (app_id) REFERENCES public.t_sys_app(id) ON DELETE CASCADE;


--
-- Name: t_sys_user_app_pin fk_sys_user_app_pin_user; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_user_app_pin
    ADD CONSTRAINT fk_sys_user_app_pin_user FOREIGN KEY (user_id) REFERENCES public.t_sys_user(id) ON DELETE CASCADE;


--
-- Name: t_sys_user_assignment fk_sys_user_assignment_org; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_user_assignment
    ADD CONSTRAINT fk_sys_user_assignment_org FOREIGN KEY (org_id) REFERENCES public.t_sys_org(id);


--
-- Name: t_sys_user_assignment fk_sys_user_assignment_user; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_user_assignment
    ADD CONSTRAINT fk_sys_user_assignment_user FOREIGN KEY (user_id) REFERENCES public.t_sys_user(id);


--
-- Name: t_sys_user fk_sys_user_avatar_attachment; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_user
    ADD CONSTRAINT fk_sys_user_avatar_attachment FOREIGN KEY (avatar_attachment_id) REFERENCES public.t_sys_attachment(id);


--
-- Name: t_sys_user_home_quick_launch fk_sys_user_home_quick_launch_app; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_user_home_quick_launch
    ADD CONSTRAINT fk_sys_user_home_quick_launch_app FOREIGN KEY (app_id) REFERENCES public.t_sys_app(id) ON DELETE CASCADE;


--
-- Name: t_sys_user_home_quick_launch fk_sys_user_home_quick_launch_menu; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_user_home_quick_launch
    ADD CONSTRAINT fk_sys_user_home_quick_launch_menu FOREIGN KEY (menu_id) REFERENCES public.t_sys_menu(id) ON DELETE CASCADE;


--
-- Name: t_sys_user_home_quick_launch fk_sys_user_home_quick_launch_user; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_user_home_quick_launch
    ADD CONSTRAINT fk_sys_user_home_quick_launch_user FOREIGN KEY (user_id) REFERENCES public.t_sys_user(id) ON DELETE CASCADE;


--
-- Name: t_sys_ui_config fk_ui_config_header_logo_attachment; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_ui_config
    ADD CONSTRAINT fk_ui_config_header_logo_attachment FOREIGN KEY (header_logo_attachment_id) REFERENCES public.t_sys_attachment(id);


--
-- Name: t_sys_ui_config fk_ui_config_login_banner_attachment; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_ui_config
    ADD CONSTRAINT fk_ui_config_login_banner_attachment FOREIGN KEY (login_banner_attachment_id) REFERENCES public.t_sys_attachment(id);


--
-- Name: t_sys_ui_config fk_ui_config_login_logo_attachment; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_ui_config
    ADD CONSTRAINT fk_ui_config_login_logo_attachment FOREIGN KEY (login_logo_attachment_id) REFERENCES public.t_sys_attachment(id);


--
-- Name: qrtz_blob_triggers qrtz_blob_triggers_sched_name_trigger_name_trigger_group_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.qrtz_blob_triggers
    ADD CONSTRAINT qrtz_blob_triggers_sched_name_trigger_name_trigger_group_fkey FOREIGN KEY (sched_name, trigger_name, trigger_group) REFERENCES public.qrtz_triggers(sched_name, trigger_name, trigger_group);


--
-- Name: qrtz_cron_triggers qrtz_cron_triggers_sched_name_trigger_name_trigger_group_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.qrtz_cron_triggers
    ADD CONSTRAINT qrtz_cron_triggers_sched_name_trigger_name_trigger_group_fkey FOREIGN KEY (sched_name, trigger_name, trigger_group) REFERENCES public.qrtz_triggers(sched_name, trigger_name, trigger_group);


--
-- Name: qrtz_simple_triggers qrtz_simple_triggers_sched_name_trigger_name_trigger_group_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.qrtz_simple_triggers
    ADD CONSTRAINT qrtz_simple_triggers_sched_name_trigger_name_trigger_group_fkey FOREIGN KEY (sched_name, trigger_name, trigger_group) REFERENCES public.qrtz_triggers(sched_name, trigger_name, trigger_group);


--
-- Name: qrtz_simprop_triggers qrtz_simprop_triggers_sched_name_trigger_name_trigger_grou_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.qrtz_simprop_triggers
    ADD CONSTRAINT qrtz_simprop_triggers_sched_name_trigger_name_trigger_grou_fkey FOREIGN KEY (sched_name, trigger_name, trigger_group) REFERENCES public.qrtz_triggers(sched_name, trigger_name, trigger_group);


--
-- Name: qrtz_triggers qrtz_triggers_sched_name_job_name_job_group_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.qrtz_triggers
    ADD CONSTRAINT qrtz_triggers_sched_name_job_name_job_group_fkey FOREIGN KEY (sched_name, job_name, job_group) REFERENCES public.qrtz_job_details(sched_name, job_name, job_group);


--
-- Name: t_sys_role_data_scope_org t_sys_role_data_scope_org_org_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_role_data_scope_org
    ADD CONSTRAINT t_sys_role_data_scope_org_org_id_fkey FOREIGN KEY (org_id) REFERENCES public.t_sys_org(id);


--
-- Name: t_sys_role_data_scope_org t_sys_role_data_scope_org_scope_rule_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_role_data_scope_org
    ADD CONSTRAINT t_sys_role_data_scope_org_scope_rule_id_fkey FOREIGN KEY (scope_rule_id) REFERENCES public.t_sys_role_data_scope(id) ON DELETE CASCADE;


--
-- Name: t_sys_role_data_scope t_sys_role_data_scope_role_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.t_sys_role_data_scope
    ADD CONSTRAINT t_sys_role_data_scope_role_id_fkey FOREIGN KEY (role_id) REFERENCES public.t_sys_role(id) ON DELETE CASCADE;


--
-- PostgreSQL database dump complete
--

-- 最近一次执行摘要随任务定义维护，独立于日志分区的转储和淘汰。
CREATE TABLE public.t_sys_job_runtime (
    job_id bigint PRIMARY KEY REFERENCES public.t_sys_job(id),
    execution_id bigint NOT NULL,
    start_time timestamp without time zone NOT NULL,
    end_time timestamp without time zone,
    duration_ms bigint,
    status character varying(20) NOT NULL,
    CONSTRAINT ck_sys_job_runtime_status CHECK (status IN ('RUNNING', 'SUCCESS', 'FAILED', 'SKIPPED', 'UNKNOWN'))
);
COMMENT ON TABLE public.t_sys_job_runtime IS '定时任务最近一次执行摘要';
COMMENT ON COLUMN public.t_sys_job_runtime.job_id IS '任务ID，每个已执行的任务一条';
COMMENT ON COLUMN public.t_sys_job_runtime.execution_id IS '执行实例ID，与开始时间共同标识一次执行';
COMMENT ON COLUMN public.t_sys_job_runtime.start_time IS '最近一次开始时间';
COMMENT ON COLUMN public.t_sys_job_runtime.end_time IS '结束时间';
COMMENT ON COLUMN public.t_sys_job_runtime.duration_ms IS '耗时（毫秒）';
COMMENT ON COLUMN public.t_sys_job_runtime.status IS '执行状态，与任务执行记录一致';

-- 调度任务归属当前应用，执行记录保留领域与应用快照。
ALTER TABLE public.t_sys_job ADD CONSTRAINT fk_sys_job_app FOREIGN KEY (app_id) REFERENCES public.t_sys_app(id);
COMMENT ON COLUMN public.t_sys_job.app_id IS '所属应用ID，领域由应用推导';
CREATE INDEX idx_sys_job_app ON public.t_sys_job(app_id);
COMMENT ON COLUMN public.t_sys_job_log.domain_id IS '执行时所属领域ID';
COMMENT ON COLUMN public.t_sys_job_log.domain_name IS '执行时所属领域名称';
COMMENT ON COLUMN public.t_sys_job_log.app_id IS '执行时所属应用ID';
COMMENT ON COLUMN public.t_sys_job_log.app_name IS '执行时所属应用名称';
COMMENT ON COLUMN public.t_sys_job_log_history.domain_id IS '执行时所属领域ID';
COMMENT ON COLUMN public.t_sys_job_log_history.domain_name IS '执行时所属领域名称';
COMMENT ON COLUMN public.t_sys_job_log_history.app_id IS '执行时所属应用ID';
COMMENT ON COLUMN public.t_sys_job_log_history.app_name IS '执行时所属应用名称';
CREATE INDEX idx_sys_job_log_domain_start ON public.t_sys_job_log(domain_id, start_time DESC, id DESC);
CREATE INDEX idx_sys_job_log_app_start ON public.t_sys_job_log(app_id, start_time DESC, id DESC);
CREATE INDEX idx_sys_job_log_history_domain_start ON public.t_sys_job_log_history(domain_id, start_time DESC, id DESC);
CREATE INDEX idx_sys_job_log_history_app_start ON public.t_sys_job_log_history(app_id, start_time DESC, id DESC);

-- 固定密码策略的本地弱口令词库；初始词条来自用户提供的弱口令列表。
-- 词条是公共拒绝规则，不保存实际用户密码。匹配使用 NFC + 小写的 SHA-256 摘要。
CREATE TABLE public.t_sys_weak_password (
    id bigint PRIMARY KEY,
    word varchar(64) NOT NULL,
    match_digest char(64) NOT NULL,
    description varchar(500),
    version integer NOT NULL DEFAULT 0,
    create_time timestamp DEFAULT now(),
    update_time timestamp DEFAULT now(),
    create_user bigint,
    update_user bigint,
    CONSTRAINT uk_sys_weak_password_digest UNIQUE (match_digest),
    CONSTRAINT ck_sys_weak_password_word CHECK (char_length(word) BETWEEN 1 AND 64),
    CONSTRAINT ck_sys_weak_password_digest CHECK (match_digest ~ '^[0-9a-f]{64}$')
);
COMMENT ON TABLE public.t_sys_weak_password IS '本地弱口令词库';
COMMENT ON COLUMN public.t_sys_weak_password.id IS 'ID';
COMMENT ON COLUMN public.t_sys_weak_password.word IS '完整弱口令词条';
COMMENT ON COLUMN public.t_sys_weak_password.match_digest IS '规范化词条的SHA-256匹配摘要';
COMMENT ON COLUMN public.t_sys_weak_password.description IS '描述';
COMMENT ON COLUMN public.t_sys_weak_password.version IS '乐观锁版本号';
COMMENT ON COLUMN public.t_sys_weak_password.create_time IS '创建时间';
COMMENT ON COLUMN public.t_sys_weak_password.update_time IS '更新时间';
COMMENT ON COLUMN public.t_sys_weak_password.create_user IS '创建人';
COMMENT ON COLUMN public.t_sys_weak_password.update_user IS '修改人';

-- 密码策略仅作用于后续凭据写入，保留已有密码及默认校验行为。
CREATE TABLE public.t_sys_password_config (
    id bigint PRIMARY KEY CHECK (id = 1),
    min_length integer NOT NULL CHECK (min_length BETWEEN 4 AND 64),
    complexity_enabled boolean NOT NULL,
    version integer NOT NULL DEFAULT 0,
    create_time timestamp DEFAULT now(),
    update_time timestamp,
    create_user bigint,
    update_user bigint
);
COMMENT ON TABLE public.t_sys_password_config IS '全系统密码策略单例';
COMMENT ON COLUMN public.t_sys_password_config.id IS 'ID';
COMMENT ON COLUMN public.t_sys_password_config.min_length IS '密码最小长度';
COMMENT ON COLUMN public.t_sys_password_config.complexity_enabled IS '是否启用四类字符复杂度';
COMMENT ON COLUMN public.t_sys_password_config.version IS '乐观锁版本';
COMMENT ON COLUMN public.t_sys_password_config.create_time IS '创建时间';
COMMENT ON COLUMN public.t_sys_password_config.update_time IS '更新时间';
COMMENT ON COLUMN public.t_sys_password_config.create_user IS '创建人';
COMMENT ON COLUMN public.t_sys_password_config.update_user IS '修改人';

-- 常驻任务按代码注册；共享期望状态不因重启而重置。
CREATE TABLE public.t_sys_singleton_task (
    id bigint PRIMARY KEY,
    number varchar(120) NOT NULL UNIQUE,
    name varchar(120) NOT NULL,
    app_number varchar(120) NOT NULL REFERENCES public.t_sys_app(number),
    description varchar(1000) NOT NULL,
    controllable boolean NOT NULL,
    requested boolean NOT NULL,
    version integer NOT NULL DEFAULT 0,
    state varchar(20) NOT NULL DEFAULT 'STOPPED' CHECK (state IN ('STOPPED','STARTING','RUNNING','STOPPING','FAILED')),
    owner_instance_id varchar(120),
    run_id varchar(36),
    generation bigint NOT NULL DEFAULT 0,
    started_at timestamp,
    heartbeat_at timestamp,
    retry_at timestamp,
    last_error varchar(80)
);
CREATE TABLE public.t_sys_singleton_event (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    task_number varchar(120) NOT NULL REFERENCES public.t_sys_singleton_task(number),
    occurred_at timestamp NOT NULL DEFAULT localtimestamp,
    event_type varchar(30) NOT NULL,
    instance_id varchar(120),
    run_id varchar(36),
    reason varchar(80)
);
CREATE INDEX idx_singleton_event_task ON public.t_sys_singleton_event(task_number, id DESC);
COMMENT ON TABLE public.t_sys_singleton_task IS '集群单例任务共享控制与运行状态';
COMMENT ON TABLE public.t_sys_singleton_event IS '集群单例任务近期运行事件，每任务保留最近200条';

COMMENT ON COLUMN public.t_sys_singleton_task.id IS 'ID';
COMMENT ON COLUMN public.t_sys_singleton_task.number IS '编码';
COMMENT ON COLUMN public.t_sys_singleton_task.name IS '名称';
COMMENT ON COLUMN public.t_sys_singleton_task.app_number IS '所属应用编码';
COMMENT ON COLUMN public.t_sys_singleton_task.description IS '任务说明';
COMMENT ON COLUMN public.t_sys_singleton_task.controllable IS '是否允许管理端启停';
COMMENT ON COLUMN public.t_sys_singleton_task.requested IS '期望是否运行';
COMMENT ON COLUMN public.t_sys_singleton_task.version IS '启停命令乐观锁版本';
COMMENT ON COLUMN public.t_sys_singleton_task.state IS '实际运行状态';
COMMENT ON COLUMN public.t_sys_singleton_task.owner_instance_id IS '当前执行实例';
COMMENT ON COLUMN public.t_sys_singleton_task.run_id IS '本次运行身份';
COMMENT ON COLUMN public.t_sys_singleton_task.generation IS '执行代际';
COMMENT ON COLUMN public.t_sys_singleton_task.started_at IS '本次开始时间';
COMMENT ON COLUMN public.t_sys_singleton_task.heartbeat_at IS '最近心跳时间';
COMMENT ON COLUMN public.t_sys_singleton_task.retry_at IS '退避截止时间';
COMMENT ON COLUMN public.t_sys_singleton_task.last_error IS '安全失败分类';
COMMENT ON COLUMN public.t_sys_singleton_event.id IS 'ID';
COMMENT ON COLUMN public.t_sys_singleton_event.task_number IS '任务编码';
COMMENT ON COLUMN public.t_sys_singleton_event.occurred_at IS '事件时间';
COMMENT ON COLUMN public.t_sys_singleton_event.event_type IS '事件类型';
COMMENT ON COLUMN public.t_sys_singleton_event.instance_id IS '执行实例';
COMMENT ON COLUMN public.t_sys_singleton_event.run_id IS '运行身份';
COMMENT ON COLUMN public.t_sys_singleton_event.reason IS '安全原因分类';

-- 默认角色独立于手工授权，空角色表示未设置；固定单例和版本共同保护并发切换。
CREATE TABLE public.t_sys_role_default (
    id bigint PRIMARY KEY CHECK (id = 1),
    role_id bigint REFERENCES public.t_sys_role(id),
    version integer NOT NULL DEFAULT 0
);
COMMENT ON TABLE public.t_sys_role_default IS '全局默认角色配置';
COMMENT ON COLUMN public.t_sys_role_default.id IS 'ID';
COMMENT ON COLUMN public.t_sys_role_default.role_id IS '默认角色ID，空表示未设置';
COMMENT ON COLUMN public.t_sys_role_default.version IS '并发版本号';

-- 停用或封存组织时，手工授权与默认授权同时失效。保留手工关系以支持重新启用。
CREATE VIEW public.v_sys_user_effective_role AS
WITH available_assignment AS NOT MATERIALIZED (
    SELECT assignment.user_id, assignment.org_id, account.username
    FROM public.t_sys_user_assignment assignment
    JOIN public.t_sys_user account ON account.id = assignment.user_id
    JOIN public.t_sys_org org ON org.id = assignment.org_id
    WHERE account.enabled
      AND org.enabled AND NOT org.archived
)
SELECT assignment.user_id, assignment.org_id, manual.role_id
FROM available_assignment assignment
JOIN public.t_sys_user_role manual USING (user_id, org_id)
UNION
SELECT assignment.user_id, assignment.org_id, defaults.role_id
FROM available_assignment assignment
CROSS JOIN public.t_sys_role_default defaults
WHERE defaults.role_id IS NOT NULL AND assignment.username <> 'administrator';
COMMENT ON VIEW public.v_sys_user_effective_role IS '用户组织有效角色：手工授权与默认角色的并集';

-- 箴言按北京时间所属时段随机展示。同一句可以在不同时段使用，同一时段内不重复。
CREATE TABLE public.t_sys_motto (
    id bigint PRIMARY KEY,
    period varchar(16) NOT NULL,
    content varchar(100) NOT NULL,
    version integer NOT NULL DEFAULT 0,
    create_time timestamp DEFAULT now(),
    update_time timestamp DEFAULT now(),
    create_user bigint,
    update_user bigint,
    CONSTRAINT ck_sys_motto_period CHECK (period IN ('MORNING', 'NOON', 'AFTERNOON', 'EVENING')),
    CONSTRAINT ck_sys_motto_content CHECK (btrim(content) <> '' AND content !~ '[[:cntrl:]]'),
    CONSTRAINT uk_sys_motto_period_content UNIQUE (period, content)
);
COMMENT ON TABLE public.t_sys_motto IS '头像弹层箴言';
COMMENT ON COLUMN public.t_sys_motto.id IS 'ID';
COMMENT ON COLUMN public.t_sys_motto.period IS '展示时段（MORNING 上午、NOON 中午、AFTERNOON 下午、EVENING 晚上）';
COMMENT ON COLUMN public.t_sys_motto.content IS '箴言内容';
COMMENT ON COLUMN public.t_sys_motto.version IS '乐观锁版本号';
COMMENT ON COLUMN public.t_sys_motto.create_time IS '创建时间';
COMMENT ON COLUMN public.t_sys_motto.update_time IS '更新时间';
COMMENT ON COLUMN public.t_sys_motto.create_user IS '创建人';
COMMENT ON COLUMN public.t_sys_motto.update_user IS '修改人';

-- 分区结构由 Flyway 定义。运维入口无参数，只能补建白名单内当月和未来六个月的在线分区。
CREATE FUNCTION public.sm_partition_matches(parent_name text, child_name text, month_start date)
RETURNS boolean LANGUAGE sql STABLE SET search_path = pg_catalog SET DateStyle = 'ISO, YMD' AS $$
    SELECT EXISTS (
        SELECT FROM pg_inherits inheritance
        JOIN pg_class child ON child.oid = inheritance.inhrelid
        WHERE inheritance.inhparent = to_regclass(format('public.%I', parent_name))
          AND child.oid = to_regclass(format('public.%I', child_name))
          AND child.relispartition AND NOT inheritance.inhdetachpending
          AND pg_get_expr(child.relpartbound, child.oid) = CASE WHEN month_start IS NULL THEN 'DEFAULT'
              ELSE format('FOR VALUES FROM (%L) TO (%L)', month_start::timestamp, month_start + interval '1 month') END
    )
$$;
COMMENT ON FUNCTION public.sm_partition_matches(text, text, date) IS '核对分区父表与真实边界，月份为空表示核对默认分区';

CREATE FUNCTION public.sm_partition_issues(check_default_rows boolean DEFAULT true)
RETURNS TABLE(parent_name text, issue text, month_start date, alert_after timestamp)
LANGUAGE plpgsql STABLE SET search_path = pg_catalog SET lock_timeout = '2s' AS $$
DECLARE
    current_month date := date_trunc('month', CURRENT_TIMESTAMP AT TIME ZONE 'Asia/Shanghai')::date;
    child_name text;
    has_rows boolean;
BEGIN
    FOREACH parent_name IN ARRAY ARRAY['t_sys_login_log', 't_sys_operate_log', 't_sys_sql_log',
            't_sys_script_log', 't_sys_job_log', 't_sys_openapi_invocation_log', 't_sys_inbox_recipient']
    LOOP
        month_start := NULL;
        alert_after := NULL;
        child_name := parent_name || '_default';
        IF NOT public.sm_partition_matches(parent_name, child_name, NULL) THEN
            issue := '默认分区缺失或归属异常';
            RETURN NEXT;
        ELSIF check_default_rows THEN
            EXECUTE format('SELECT EXISTS (SELECT FROM public.%I)', child_name) INTO has_rows;
            IF has_rows THEN
                issue := '默认分区存在待处理数据';
                RETURN NEXT;
            END IF;
        END IF;
        FOR month_offset IN 0..6 LOOP
            month_start := (current_month + make_interval(months => month_offset))::date;
            child_name := parent_name || '_p' || to_char(month_start, 'YYYYMM');
            IF NOT public.sm_partition_matches(parent_name, child_name, month_start) THEN
                IF to_regclass(format('public.%I', child_name)) IS NULL THEN
                    issue := '月分区缺失';
                    -- 每月首日零点窗口前移，给 01:30 的首次补建留足时间。只延后新增尾月的告警。
                    alert_after := CASE WHEN month_offset = 6 THEN current_month + interval '2 hours' END;
                ELSE
                    issue := '月分区归属或边界异常';
                    alert_after := NULL;
                END IF;
                RETURN NEXT;
            END IF;
        END LOOP;
    END LOOP;
END
$$;
COMMENT ON FUNCTION public.sm_partition_issues(boolean) IS '按北京时间逐月核对系统在线分区及默认分区，仅返回异常';

CREATE FUNCTION public.sm_lock_partition_maintenance()
RETURNS void LANGUAGE sql SET search_path = pg_catalog AS $$
    SELECT pg_advisory_xact_lock(193654, 1)
$$;
COMMENT ON FUNCTION public.sm_lock_partition_maintenance() IS '系统分区补建、转储和淘汰共用事务锁';

CREATE FUNCTION public.sm_maintain_partitions()
RETURNS integer LANGUAGE plpgsql SET search_path = pg_catalog SET lock_timeout = '2s' AS $$
DECLARE
    missing record;
    child_name text;
    created integer := 0;
BEGIN
    -- 窗口完整时不争用写锁，避免另一节点正在归档旧月份导致健康节点启动失败。
    -- 锁前只查系统目录，不能先读默认分区后等待事务锁，否则会与另一节点挂接时的排他锁互相等待。
    IF NOT EXISTS (SELECT FROM public.sm_partition_issues(false) WHERE month_start IS NOT NULL) THEN
        RETURN 0;
    END IF;
    -- 与归档和淘汰共用事务锁，覆盖并发启动、不同任务定义及手工触发。持锁后重读缺口。
    PERFORM public.sm_lock_partition_maintenance();
    FOR missing IN SELECT parent_name, month_start FROM public.sm_partition_issues(false) WHERE month_start IS NOT NULL LOOP
        child_name := missing.parent_name || '_p' || to_char(missing.month_start, 'YYYYMM');
        IF to_regclass(format('public.%I', child_name)) IS NOT NULL THEN
            CONTINUE;
        END IF;
        BEGIN
            -- 先独立建表再挂接，减小在线父表锁强度。父表索引和外键由 PostgreSQL 在挂接时维护。
            EXECUTE format('CREATE TABLE public.%I (LIKE public.%I INCLUDING DEFAULTS INCLUDING CONSTRAINTS)',
                    child_name, missing.parent_name);
            EXECUTE format('ALTER TABLE public.%I ATTACH PARTITION public.%I FOR VALUES FROM (%L) TO (%L)',
                    missing.parent_name, child_name, missing.month_start, missing.month_start + interval '1 month');
            created := created + 1;
        EXCEPTION WHEN check_violation OR invalid_object_definition THEN
            -- 默认分区有同月数据或真实范围重叠时，回滚该月建表。保留原数据，其他月份继续，调用方复检并告警。
            RAISE WARNING '分区 % 范围冲突，请核对实际边界及默认分区', child_name;
        END;
    END LOOP;
    RETURN created;
END
$$;
COMMENT ON FUNCTION public.sm_maintain_partitions() IS '补建系统日志及站内信在线月分区，只增不删';

-- 初次安装也须有完整可写窗口，应用启动及日常维护会再次核对。
SELECT public.sm_maintain_partitions();

-- 用户导入只保留受控结果和文件引用，不保存明文密码或上传内容。
CREATE TABLE public.t_sys_user_import_receipt (
    id bigint PRIMARY KEY,
    request_id varchar(36) NOT NULL UNIQUE,
    owner_user_id bigint NOT NULL,
    request_digest varchar(64) NOT NULL,
    result_json text NOT NULL,
    summarized boolean NOT NULL DEFAULT false,
    create_time timestamp DEFAULT localtimestamp NOT NULL,
    update_time timestamp DEFAULT localtimestamp NOT NULL,
    version integer DEFAULT 0 NOT NULL
);
COMMENT ON TABLE public.t_sys_user_import_receipt IS '用户导入回执';
COMMENT ON COLUMN public.t_sys_user_import_receipt.id IS 'ID';
COMMENT ON COLUMN public.t_sys_user_import_receipt.request_id IS '客户端导入请求标识';
COMMENT ON COLUMN public.t_sys_user_import_receipt.owner_user_id IS '导入发起用户ID';
COMMENT ON COLUMN public.t_sys_user_import_receipt.request_digest IS '源文件内容及导入参数的摘要';
COMMENT ON COLUMN public.t_sys_user_import_receipt.result_json IS '按批累计的提交行号、结果说明和文件制品引用';
COMMENT ON COLUMN public.t_sys_user_import_receipt.create_time IS '创建时间';
COMMENT ON COLUMN public.t_sys_user_import_receipt.update_time IS '更新时间';
COMMENT ON COLUMN public.t_sys_user_import_receipt.version IS '乐观锁版本号';
COMMENT ON COLUMN public.t_sys_user_import_receipt.summarized IS '是否已过明细保留期并精简为幂等标记和统计数量';
CREATE INDEX idx_sys_user_import_receipt_cleanup ON public.t_sys_user_import_receipt (update_time, id) WHERE NOT summarized;

-- 组织编码可以修改，但旧模板不能因编码分配给另一组织而悄悄改变任职。
CREATE TABLE public.t_sys_org_number_history (
    number varchar(255) PRIMARY KEY,
    org_id bigint NOT NULL REFERENCES public.t_sys_org(id),
    create_time timestamp NOT NULL DEFAULT localtimestamp
);
COMMENT ON TABLE public.t_sys_org_number_history IS '组织当前及历史编码归属';
COMMENT ON COLUMN public.t_sys_org_number_history.number IS '编码';
COMMENT ON COLUMN public.t_sys_org_number_history.org_id IS '首次使用该编码的组织ID';
COMMENT ON COLUMN public.t_sys_org_number_history.create_time IS '创建时间';
CREATE INDEX idx_sys_org_number_history_org ON public.t_sys_org_number_history (org_id);

-- 平台、可选领域的预置数据和运行时写入走同一条路径，仅原组织可重新启用旧编码。
CREATE FUNCTION public.record_sys_org_number() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF TG_OP = 'UPDATE' AND OLD.number = NEW.number THEN
        RETURN NEW;
    END IF;
    INSERT INTO public.t_sys_org_number_history AS history (number, org_id)
    VALUES (NEW.number, NEW.id)
    ON CONFLICT (number) DO UPDATE SET org_id = EXCLUDED.org_id
    WHERE history.org_id = EXCLUDED.org_id;
    IF NOT FOUND THEN
        RAISE EXCEPTION USING ERRCODE = '23505', MESSAGE = '组织编码已被其他组织使用';
    END IF;
    RETURN NEW;
END;
$$;
CREATE TRIGGER trg_sys_org_number_history AFTER INSERT OR UPDATE OF number ON public.t_sys_org
    FOR EACH ROW EXECUTE FUNCTION public.record_sys_org_number();
