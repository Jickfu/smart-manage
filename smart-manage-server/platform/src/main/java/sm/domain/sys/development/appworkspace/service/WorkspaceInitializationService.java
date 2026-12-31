package sm.domain.sys.development.appworkspace.service;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import cn.dev33.satoken.stp.StpUtil;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import sm.domain.sys.development.appworkspace.constant.WorkspacePermission;
import sm.domain.sys.development.appworkspace.model.form.WorkspaceInitializationForm;
import sm.domain.sys.development.appworkspace.model.vo.WorkspaceInitializationVO;
import sm.domain.sys.development.appworkspace.model.vo.WorkspaceInitializationVO.Dataset;
import sm.domain.sys.development.billdesign.service.BillReadinessService;
import sm.domain.sys.development.billexchange.model.vo.BillImportResultVO;
import sm.domain.sys.development.billexchange.service.BillExchangeService;
import sm.system.aop.log.BizLog;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;
import sm.system.security.authorization.AdministratorOnly;
import sm.system.security.context.CurrentUserContext;

/** 现场资料按对象独立交付。执行前重查归属和业务权限，一个文件复用一个业务导入事务及回执。 */
@Service
@AdministratorOnly
@RequiredArgsConstructor
public class WorkspaceInitializationService {
    private final WorkspaceDirectory directory;
    private final WorkspaceAccess access;
    private final BillReadinessService bills;
    private final BillExchangeService exchange;
    private final CurrentUserContext current;

    public WorkspaceInitializationVO plan(String application) {
        long appId = require(application);
        long org = current.getOrgId();
        boolean enabled = directory.catalog().stream().anyMatch(item -> item.id() == appId && item.enabled());
        var datasets = new LinkedHashMap<String, Dataset>();
        for (var data : bills.datasets(application, org)) {
            datasets.put(data.key(), new Dataset(data.key(), data.name(), data.version(), data.global(), data.populated(), data.automatic(), data.dependencies()));
        }
        return new WorkspaceInitializationVO(org, enabled, ordered(datasets));
    }

    static List<Dataset> ordered(Map<String, Dataset> datasets) {
        // 仅在本应用内排序。跨应用依赖保留编码供核对，不能借初始化向外部应用写入数据。
        var pending = new LinkedHashMap<String, Integer>();
        var dependents = new HashMap<String, List<String>>();
        var ready = new ArrayDeque<String>();
        for (var row : datasets.values()) {
            int count = 0;
            for (String key : row.dependencies()) {
                if (datasets.containsKey(key)) {
                    dependents.computeIfAbsent(key, ignored -> new ArrayList<>()).add(row.objectKey());
                    count++;
                }
            }
            pending.put(row.objectKey(), count);
            if (count == 0) {
                ready.add(row.objectKey());
            }
        }
        var ordered = new ArrayList<Dataset>();
        while (!ready.isEmpty()) {
            String key = ready.remove();
            pending.remove(key);
            ordered.add(datasets.get(key));
            for (String child : dependents.getOrDefault(key, List.of())) {
                if (pending.merge(child, -1, Integer::sum) == 0) {
                    ready.add(child);
                }
            }
        }
        // 可选引用可能形成环，允许先准备不含可选引用的资料，正式写入仍要校验每个引用。
        pending.keySet().forEach(key -> ordered.add(datasets.get(key)));
        return List.copyOf(ordered);
    }

    public BillImportResultVO preview(WorkspaceInitializationForm form, MultipartFile file) {
        return execute(form, file, true);
    }

    @BizLog(value = "初始化应用基础资料", recordRequest = false, recordResponse = false)
    public BillImportResultVO initialize(WorkspaceInitializationForm form, MultipartFile file) {
        return execute(form, file, false);
    }

    private BillImportResultVO execute(WorkspaceInitializationForm form, MultipartFile file, boolean preview) {
        require(form.application());
        if (!form.objectKey().startsWith(form.application() + ".") || current.getOrgId() != form.expectedOrgId()) {
            throw new BizException(ResultEnum.PARAM_ERROR, "应用或组织已变化，请重新打开初始化清单");
        }
        var data = bills.dataset(form.objectKey(), form.expectedOrgId());
        if (data.isEmpty() || data.get().automatic() || data.get().version() != form.publishedVersion()) {
            throw new BizException(ResultEnum.PARAM_ERROR, "请选择当前版本且使用手工编码的基础资料");
        }
        return exchange.initialize(form.objectKey(), form.publishedVersion(), form.expectedOrgId(), form.requestId(), file, preview);
    }

    private long require(String application) {
        StpUtil.checkPermissionAnd(WorkspacePermission.LIST_PAGE, WorkspacePermission.CATALOG, WorkspacePermission.READINESS, WorkspacePermission.INITIALIZE);
        access.require("DESIGN", true);
        return directory.require(application);
    }
}
