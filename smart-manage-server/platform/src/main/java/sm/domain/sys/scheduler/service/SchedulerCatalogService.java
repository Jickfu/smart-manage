package sm.domain.sys.scheduler.service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import sm.domain.sys.scheduler.mapper.JobLogMapper;
import sm.domain.sys.scheduler.mapper.JobMapper;
import sm.domain.sys.scheduler.model.vo.SchedulerCatalogNodeVO;
import sm.domain.sys.scheduler.model.vo.SchedulerCatalogRowVO;

/** 调度列表专用目录，目录查询沿用各自列表权限。 */
@Service
@RequiredArgsConstructor
public class SchedulerCatalogService {
    private final JobMapper jobMapper;
    private final JobLogMapper jobLogMapper;

    public List<SchedulerCatalogNodeVO> jobs() {
        return assembleCatalog(jobMapper.selectCatalog());
    }

    public List<SchedulerCatalogNodeVO> executions() {
        return assembleCatalog(jobLogMapper.selectCatalog());
    }

    private List<SchedulerCatalogNodeVO> assembleCatalog(List<SchedulerCatalogRowVO> rows) {
        Map<Long, SchedulerCatalogNodeVO> domains = new LinkedHashMap<>();
        Map<Long, SchedulerCatalogNodeVO> apps = new LinkedHashMap<>();
        for (SchedulerCatalogRowVO row : rows) {
            SchedulerCatalogNodeVO domain = domains.computeIfAbsent(row.getDomainId(), domainId -> new SchedulerCatalogNodeVO("domain:" + domainId, row.getDomainName(), new ArrayList<>()));
            if (row.getAppId() == null) {
                continue;
            }
            SchedulerCatalogNodeVO app = apps.computeIfAbsent(row.getAppId(), appId -> {
                var node = new SchedulerCatalogNodeVO("app:" + row.getDomainId() + ":" + appId, row.getAppName(), new ArrayList<>());
                domain.children().add(node);
                return node;
            });
            if (row.getJobId() != null) {
                // 任务可能改名或改属，叶子只携带任务 ID，查询时才能覆盖变更前的执行记录。
                app.children().add(new SchedulerCatalogNodeVO("job:" + row.getJobId(), row.getJobTitle(), List.of()));
            }
        }
        return new ArrayList<>(domains.values());
    }
}
