package sm.domain.sys.message.home.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import sm.domain.sys.message.email.constant.EmailPermission;
import sm.domain.sys.message.home.model.vo.BroadcastSummaryVO;
import sm.domain.sys.message.home.model.vo.EmailSummaryVO;
import sm.domain.sys.message.home.service.MessageHomeService;
import sm.domain.sys.message.inbox.constant.InboxMessagePermission;
import sm.system.response.Result;

@RestController
@RequiredArgsConstructor
@Tag(name = "消息服务-首页")
public class MessageHomeController {
    private final MessageHomeService service;

    @GetMapping("/sys/message/home/email")
    @Operation(summary = "邮件投递概况", description = "当前队列以及按北京时间完成日期统计的近七日任务")
    @SaCheckPermission(EmailPermission.RECORD_LIST)
    public Result<EmailSummaryVO> email() {
        return Result.success(service.email());
    }

    @GetMapping("/sys/message/home/broadcast")
    @Operation(summary = "全站公告概况", description = "仅统计全站公告发布状态，不包含业务通知和个人收件记录")
    @SaCheckPermission(InboxMessagePermission.LIST)
    public Result<BroadcastSummaryVO> broadcast() {
        return Result.success(service.broadcast());
    }
}
