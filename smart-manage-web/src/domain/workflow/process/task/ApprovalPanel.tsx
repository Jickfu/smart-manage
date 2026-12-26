import { type Ref, useImperativeHandle } from 'react';
import { Button, Input, Tag } from 'antd';
import { actionLabel, instanceLabel, taskLabels } from '../runtime/presentation';
import type { FlowTask, InstanceDetail } from '../runtime/types';
import '../runtime/runtime.css';

interface PanelProps {
  confirmationScope: Ref<symbol>;
  record: InstanceDetail;
  task?: FlowTask;
  pending: boolean;
  stale: boolean;
  opinion: string;
  onOpinion: (opinion: string) => void;
  onDecision: (approved: boolean) => void;
}

export default function ApprovalPanel({
  confirmationScope,
  record,
  task,
  pending,
  stale,
  opinion,
  onOpinion,
  onDecision,
}: PanelProps) {
  // 材料页撤下侧栏即撤销当前确认。即使重新打开同一份材料，也会得到新的标识。
  useImperativeHandle(confirmationScope, () => Symbol(), []);
  const manual = task?.nodeType?.toLowerCase() === 'manual';
  const seats = record.tasks.filter(
    (item) => item.nodeId === record.currentNodeId && item.status !== 'CANCELLED',
  );
  const waiting = seats.filter((item) => item.status === 'TODO');
  return (
    <section className="sm-workflow-approval" aria-label="任务审批">
      <div className="sm-workflow-approval-heading">
        <strong>
          {record.definitionName} · 第 {record.round} 轮
        </strong>
        <Tag color={record.status === 'RUNNING' ? 'processing' : 'default'}>
          {instanceLabel(record)}
        </Tag>
      </div>
      <div className="sm-workflow-approval-scroll">
        <dl className="sm-workflow-approval-info">
          <dt>申请人</dt>
          <dd>{record.applicantName}</dd>
          <dt>当前节点</dt>
          <dd>{record.currentNodeName || '已结束'}</dd>
          {seats.length > 1 && (
            <>
              <dt>办理进度</dt>
              <dd>
                {seats.length - waiting.length} / {seats.length} 人已办，
                {seats.filter((seat) => seat.approved).length} 人同意
              </dd>
            </>
          )}
          {waiting.length > 0 && (
            <>
              <dt>待办理</dt>
              <dd>{waiting.map((item) => item.assigneeName || '未分配').join('、')}</dd>
            </>
          )}
          {record.reason && (
            <>
              <dt>原因</dt>
              <dd>{record.reason}</dd>
            </>
          )}
          {record.receipt && (
            <>
              <dt>业务回执</dt>
              <dd>{record.receipt}</dd>
            </>
          )}
        </dl>
        <h3>流转记录</h3>
        <ol className="sm-workflow-trace">
          {record.logs.map((log) => (
            <li key={log.id}>
              <strong>{[log.nodeName, actionLabel(log)].filter(Boolean).join(' · ')}</strong>
              <div>
                {log.actorName || '系统'} · <time>{log.createTime}</time>
              </div>
              {log.opinion && <p>{log.opinion}</p>}
            </li>
          ))}
        </ol>
      </div>
      {(task || (stale && opinion)) && (
        <div className="sm-workflow-decision">
          {stale && (
            <p role="status">该任务已变化，已保留未提交意见供复制。请返回列表核对最新任务。</p>
          )}
          <label>
            <strong>{manual ? '办理内容' : '审批意见'}</strong>
            <Input.TextArea
              value={opinion}
              onChange={(event) => onOpinion(event.target.value)}
              readOnly={stale}
              disabled={pending}
              maxLength={2000}
              autoSize={{ minRows: 3, maxRows: 6 }}
              placeholder={manual ? '请填写办理内容' : '驳回时请填写原因'}
            />
          </label>
          {task && !stale && (
            <div className="sm-workflow-decision-actions">
              <Tag>{taskLabels[task.status]}</Tag>
              <Button type="primary" disabled={pending} onClick={() => onDecision(true)}>
                {manual ? '完成' : '同意'}
              </Button>
              {!manual && (
                <Button danger disabled={pending} onClick={() => onDecision(false)}>
                  驳回
                </Button>
              )}
            </div>
          )}
        </div>
      )}
    </section>
  );
}
