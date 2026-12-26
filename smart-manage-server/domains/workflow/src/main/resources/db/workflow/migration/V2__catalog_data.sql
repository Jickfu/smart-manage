INSERT INTO t_sys_domain (id,name,number,seq) VALUES (580000000000000001,'工作流','workflow',30);
INSERT INTO t_sys_app (id,name,number,icon,domain_id,seq) VALUES (580000000000000002,'流程管理','process','ApartmentOutlined',580000000000000001,10);

INSERT INTO t_sys_feature (id,feature_key,app_id,default_name,default_seq) VALUES (580000000000000011,'workflow/process/design',580000000000000002,'流程设计',10);
INSERT INTO t_sys_permission (id,name,number,feature_id) VALUES
(580000000000000100,'流程设计-入口','workflow:process:design',580000000000000011),
(580000000000000101,'流程设计-查询','workflow:process:design:listPage',580000000000000011),
(580000000000000102,'流程设计-详情','workflow:process:design:detail',580000000000000011),
(580000000000000103,'流程设计-保存','workflow:process:design:save',580000000000000011),
(580000000000000104,'流程设计-发布','workflow:process:design:publish',580000000000000011),
(580000000000000105,'流程设计-删除草稿','workflow:process:design:delete',580000000000000011);
INSERT INTO t_sys_menu (id,number,name,level,app_id,permission_id,path,component,icon,sort,feature_id,target_type) VALUES
(580000000000000100,'workflow_design','流程设计',1,580000000000000002,580000000000000100,'/workflow/process/design','workflow/process/design','ApartmentOutlined',10,580000000000000011,'INTERNAL_PAGE');

INSERT INTO t_sys_feature (id,feature_key,app_id,default_name,default_seq) VALUES (580000000000000012,'workflow/process/management',580000000000000002,'流程管理',20);
INSERT INTO t_sys_permission (id,name,number,feature_id) VALUES
(580000000000000200,'流程管理-入口','workflow:process:management',580000000000000012),
(580000000000000201,'流程管理-查询','workflow:process:management:listPage',580000000000000012),
(580000000000000202,'流程管理-详情','workflow:process:management:detail',580000000000000012),
(580000000000000203,'流程管理-保存','workflow:process:management:save',580000000000000012),
(580000000000000204,'流程管理-启停','workflow:process:management:enable',580000000000000012);
INSERT INTO t_sys_menu (id,number,name,level,app_id,permission_id,path,component,icon,sort,feature_id,target_type) VALUES
(580000000000000200,'workflow_management','流程管理',1,580000000000000002,580000000000000200,'/workflow/process/management','workflow/process/management','ControlOutlined',20,580000000000000012,'INTERNAL_PAGE');

INSERT INTO t_sys_feature (id,feature_key,app_id,default_name,default_seq) VALUES (580000000000000013,'workflow/process/instance',580000000000000002,'流程实例',30);
INSERT INTO t_sys_permission (id,name,number,feature_id) VALUES
(580000000000000300,'流程实例-入口','workflow:process:instance',580000000000000013),
(580000000000000301,'流程实例-查询','workflow:process:instance:listPage',580000000000000013),
(580000000000000302,'流程实例-详情','workflow:process:instance:detail',580000000000000013),
(580000000000000303,'流程实例-挂起','workflow:process:instance:suspend',580000000000000013),
(580000000000000304,'流程实例-恢复','workflow:process:instance:resume',580000000000000013),
(580000000000000305,'流程实例-终止','workflow:process:instance:terminate',580000000000000013);
INSERT INTO t_sys_menu (id,number,name,level,app_id,permission_id,path,component,icon,sort,feature_id,target_type) VALUES
(580000000000000300,'workflow_instance','流程实例',1,580000000000000002,580000000000000300,'/workflow/process/instance','workflow/process/instance','DeploymentUnitOutlined',30,580000000000000013,'INTERNAL_PAGE');

INSERT INTO t_sys_feature (id,feature_key,app_id,default_name,default_seq) VALUES (580000000000000014,'workflow/process/log',580000000000000002,'流转日志',40);
INSERT INTO t_sys_permission (id,name,number,feature_id) VALUES
(580000000000000400,'流转日志-入口','workflow:process:log',580000000000000014),
(580000000000000401,'流转日志-查询','workflow:process:log:listPage',580000000000000014);
INSERT INTO t_sys_menu (id,number,name,level,app_id,permission_id,path,component,icon,sort,feature_id,target_type) VALUES
(580000000000000400,'workflow_log','流转日志',1,580000000000000002,580000000000000400,'/workflow/process/log','workflow/process/log','ProfileOutlined',40,580000000000000014,'INTERNAL_PAGE');

INSERT INTO t_sys_feature (id,feature_key,app_id,default_name,default_seq) VALUES (580000000000000015,'workflow/process/history',580000000000000002,'历史流程',50);
INSERT INTO t_sys_permission (id,name,number,feature_id) VALUES
(580000000000000500,'历史流程-入口','workflow:process:history',580000000000000015),
(580000000000000501,'历史流程-查询','workflow:process:history:listPage',580000000000000015);
INSERT INTO t_sys_menu (id,number,name,level,app_id,permission_id,path,component,icon,sort,feature_id,target_type) VALUES
(580000000000000500,'workflow_history','历史流程',1,580000000000000002,580000000000000500,'/workflow/process/history','workflow/process/history','HistoryOutlined',50,580000000000000015,'INTERNAL_PAGE');

INSERT INTO t_sys_feature (id,feature_key,app_id,default_name,default_seq) VALUES (580000000000000016,'workflow/process/task-monitor',580000000000000002,'任务监控',60);
INSERT INTO t_sys_permission (id,name,number,feature_id) VALUES
(580000000000000600,'任务监控-入口','workflow:process:task-monitor',580000000000000016),
(580000000000000601,'任务监控-查询','workflow:process:task-monitor:listPage',580000000000000016),
(580000000000000602,'任务监控-改派','workflow:process:task-monitor:reassign',580000000000000016);
INSERT INTO t_sys_menu (id,number,name,level,app_id,permission_id,path,component,icon,sort,feature_id,target_type) VALUES
(580000000000000600,'workflow_task_monitor','任务监控',1,580000000000000002,580000000000000600,'/workflow/process/task-monitor','workflow/process/task-monitor','MonitorOutlined',60,580000000000000016,'INTERNAL_PAGE');

INSERT INTO t_sys_feature (id,feature_key,app_id,default_name,default_seq) VALUES (580000000000000017,'workflow/process/notice',580000000000000002,'消息投递记录',70);
-- 重试权限保留既有主键，保持角色授权引用稳定。
INSERT INTO t_sys_permission (id,name,number,feature_id) VALUES
(580000000000000700,'消息投递记录-入口','workflow:process:notice',580000000000000017),
(580000000000000701,'消息投递记录-查询','workflow:process:notice:listPage',580000000000000017),
(580000000000000603,'消息投递记录-重试','workflow:process:notice:retry',580000000000000017);
INSERT INTO t_sys_menu (id,number,name,level,app_id,permission_id,path,component,icon,sort,feature_id,target_type) VALUES
(580000000000000700,'workflow_notice','消息投递记录',1,580000000000000002,580000000000000700,'/workflow/process/notice','workflow/process/notice','MailOutlined',70,580000000000000017,'INTERNAL_PAGE');

INSERT INTO t_sys_feature_data_object (id,feature_id,schema_name,object_name,object_type,object_role,display_name,seq) VALUES
(580000000000000800,580000000000000011,'public','t_workflow_design','TABLE','PRIMARY','流程定义',10),
(580000000000000801,580000000000000011,'public','t_workflow_release','TABLE','DETAIL','发布版本',20),
(580000000000000802,580000000000000012,'public','t_workflow_binding','TABLE','PRIMARY','启用方案',30),
(580000000000000808,580000000000000012,'public','t_workflow_binding_history','TABLE','DETAIL','方案变更历史',31),
(580000000000000803,580000000000000013,'public','t_workflow_instance','TABLE','PRIMARY','审批实例',40),
(580000000000000804,580000000000000014,'public','t_workflow_event','TABLE','PRIMARY','流转记录',50),
(580000000000000805,580000000000000016,'public','t_workflow_task','TABLE','PRIMARY','审批任务',60),
(580000000000000806,580000000000000017,'public','t_workflow_notice','TABLE','PRIMARY','消息投递记录',70),
(580000000000000807,580000000000000013,'public','t_workflow_command','TABLE','DETAIL','命令回执',80);
