package sm.domain.workflow.process.flow.service;

import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import sm.domain.sys.base.user.contract.OrganizationMemberReader;
import sm.domain.sys.base.user.contract.UserReference;
import sm.domain.sys.base.user.contract.UserReferenceReader;
import sm.domain.workflow.process.flow.mapper.EventMapper;
import sm.domain.workflow.process.flow.mapper.NoticeMapper;
import sm.domain.workflow.process.flow.mapper.TaskMapper;
import sm.domain.workflow.process.flow.model.entity.EventEntity;
import sm.domain.workflow.process.flow.model.entity.InstanceEntity;
import sm.domain.workflow.process.flow.model.entity.NoticeEntity;
import sm.domain.workflow.process.flow.model.entity.TaskEntity;
import sm.system.exception.BizException;
import sm.system.workflow.WorkflowBusiness;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

class ExecutionNoticeTests {
    private static final String ROLE_MESSAGE = FlowRulesTests.MODEL.replace("\"type\":\"message\"", "\"type\":\"message\",\"roleIds\":[\"7\"]");
    private final TaskMapper tasks = mock(TaskMapper.class);
    private final NoticeMapper notices = mock(NoticeMapper.class);
    private final EventMapper events = mock(EventMapper.class);
    private final UserReferenceReader users = mock(UserReferenceReader.class);
    private final OrganizationMemberReader members = mock(OrganizationMemberReader.class);
    private final WorkflowBusiness provider = mock(WorkflowBusiness.class);
    private final ExecutionWriter writer = new ExecutionWriter(null, null, tasks, events, notices, users, members, null);
    private final InstanceEntity instance = new InstanceEntity();

    @BeforeEach
    void prepare() {
        instance.setOrgId(11L);
        instance.setApplicantId(101L);
        instance.setPending("ENTER");
        instance.setCurrentNodeId("long");
        when(provider.conditionFields()).thenReturn(Map.of("days", WorkflowBusiness.FieldType.NUMBER));
        when(events.insert(any(EventEntity.class))).thenReturn(1);
        when(notices.insert(any(NoticeEntity.class))).thenReturn(1);
    }

    private UserReference person(Long id) {
        return new UserReference(id, id.toString(), "用户" + id, "test" + id, null, true);
    }

    @Test
    void approvalNoticesReuseTaskRecipientsWithoutPerPersonLookups() {
        instance.setCurrentNodeId("verify");
        instance.setApplicantId(100L);
        var people = List.of(101L, 102L, 103L);
        when(members.resolveMembers(11L, Set.copyOf(people), Set.of(), false)).thenReturn(people);
        when(users.requireEnabledByIds(Set.copyOf(people))).thenReturn(Map.of(101L, person(101L), 102L, person(102L), 103L, person(103L)));
        when(tasks.insert(any(TaskEntity.class))).thenAnswer(call -> {
            TaskEntity task = call.getArgument(0);
            task.setId(1000L + task.getAssigneeId());
            return 1;
        });

        writer.advance(instance, new FlowGraph(provider, FlowRulesTests.MODEL), null);

        var sent = ArgumentCaptor.forClass(NoticeEntity.class);
        verify(notices, times(3)).insert(sent.capture());
        assertEquals(people, sent.getAllValues().stream().map(NoticeEntity::getRecipientId).toList());
        for (var notice : sent.getAllValues()) {
            assertEquals("用户" + notice.getRecipientId(), notice.getRecipientName());
            assertEquals(1000L + notice.getRecipientId(), notice.getTaskId());
        }
        verify(users).requireEnabledByIds(Set.copyOf(people));
        verifyNoMoreInteractions(users);
    }

    @Test
    void messageNodeLoadsOnlyTheResolvedRecipientsInOneBatch() {
        var people = List.of(102L, 103L);
        when(members.resolveMembers(11L, Set.of(), Set.of(7L), false)).thenReturn(people);
        when(users.requireEnabledByIds(people)).thenReturn(Map.of(102L, person(102L), 103L, person(103L)));

        writer.advance(instance, new FlowGraph(provider, ROLE_MESSAGE), null);

        var sent = ArgumentCaptor.forClass(NoticeEntity.class);
        verify(notices, times(2)).insert(sent.capture());
        assertEquals(people, sent.getAllValues().stream().map(NoticeEntity::getRecipientId).toList());
        for (var notice : sent.getAllValues()) {
            assertEquals("用户" + notice.getRecipientId(), notice.getRecipientName());
            assertEquals("已完成会审", notice.getMessage());
            assertNull(notice.getTaskId());
        }
        verify(users).requireEnabledByIds(people);
        verifyNoMoreInteractions(users);
        assertEquals("ROUTE", instance.getPending());
    }

    @Test
    void unresolvedRoleMustNotFallBackToTheApplicant() {
        var graph = new FlowGraph(provider, ROLE_MESSAGE);
        var failure = assertThrows(BizException.class, () -> writer.advance(instance, graph, null));
        assertTrue(failure.getMessage().contains("没有有效消息收件人"));
        verifyNoInteractions(users, notices);
    }

    @Test
    void unconfiguredMessageStillGoesToTheApplicant() {
        when(users.require(101L)).thenReturn(person(101L));
        writer.advance(instance, new FlowGraph(provider, FlowRulesTests.MODEL), null);
        var sent = ArgumentCaptor.forClass(NoticeEntity.class);
        verify(notices).insert(sent.capture());
        assertEquals(101L, sent.getValue().getRecipientId());
        assertEquals("用户101", sent.getValue().getRecipientName());
    }
}
