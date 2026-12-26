package sm.domain.workflow.process.flow.constant;

public final class FlowPermission {
    private FlowPermission() {
    }
    public static final String DESIGN_LIST_PAGE = "workflow:process:design:listPage";
    public static final String DESIGN_DETAIL = "workflow:process:design:detail";
    public static final String DESIGN_SAVE = "workflow:process:design:save";
    public static final String DESIGN_DELETE = "workflow:process:design:delete";
    public static final String DESIGN_PUBLISH = "workflow:process:design:publish";
    public static final String MANAGEMENT_LIST_PAGE = "workflow:process:management:listPage";
    public static final String MANAGEMENT_DETAIL = "workflow:process:management:detail";
    public static final String MANAGEMENT_SAVE = "workflow:process:management:save";
    public static final String MANAGEMENT_ENABLE = "workflow:process:management:enable";
    public static final String INSTANCE_LIST_PAGE = "workflow:process:instance:listPage";
    public static final String INSTANCE_DETAIL = "workflow:process:instance:detail";
    public static final String INSTANCE_SUSPEND = "workflow:process:instance:suspend";
    public static final String INSTANCE_RESUME = "workflow:process:instance:resume";
    public static final String INSTANCE_TERMINATE = "workflow:process:instance:terminate";
    public static final String LOG_LIST_PAGE = "workflow:process:log:listPage";
    public static final String HISTORY_LIST_PAGE = "workflow:process:history:listPage";
    public static final String TASK_MONITOR_LIST_PAGE = "workflow:process:task-monitor:listPage";
    public static final String TASK_MONITOR_REASSIGN = "workflow:process:task-monitor:reassign";
    public static final String NOTICE_LIST_PAGE = "workflow:process:notice:listPage";
    public static final String NOTICE_RETRY = "workflow:process:notice:retry";
}
