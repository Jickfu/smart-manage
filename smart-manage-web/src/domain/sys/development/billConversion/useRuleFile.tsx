import { useLayoutEffect, useRef, type RefObject } from 'react';
import type { FormInstance } from 'antd';
import { useOperationConfirm } from '@/domain/common/component/useOperationConfirm';
import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import { downloadDesignFile } from '../delivery/designFile';
import type { PermissionAction } from '@/domain/common/page/access/access';
import { useCommandMutation } from '@/domain/common/page/command/useCommandMutation';
import type { BillObjectSummary } from '../billObject/types';
import { DesignFileInput } from '../delivery/DesignFileInput';
import { billConversionApi } from './api';
import { eligible } from './routes';
import type { Rule, RuleFile, RuleFilePreview } from './types';

interface Options {
  form: RefObject<FormInstance | null>;
  application?: string;
  objects: BillObjectSummary[];
  allowed: boolean;
  creating: boolean;
  blocked: boolean;
  ready: boolean;
  rule?: Rule;
  apply: (file: RuleFilePreview) => void;
}

type Transfer = { file: File } | { draft: RuleFile };

function matchesDirectory(objects: BillObjectSummary[], file: RuleFilePreview) {
  return (['source', 'target'] as const).every((role) =>
    objects.some(
      (item) =>
        item.objectKey === file[role].objectKey &&
        item.version === file[role].version &&
        eligible(item, role),
    ),
  );
}

export function useRuleFile(options: Options) {
  const { form, application, allowed, creating, blocked, ready, rule } = options;
  const picker = useRef<HTMLInputElement>(null);
  const confirm = useOperationConfirm();
  const feedback = useOperationFeedback();
  // 应用级确认框可能跨越权限或目录刷新，确认时只允许使用仍可见的当前版本。
  const current = useRef<Options | undefined>(undefined);
  useLayoutEffect(() => {
    current.current = options;
    return () => {
      current.current = undefined;
    };
  });
  const transfer = useCommandMutation({
    mutationFn: async (input: Transfer) => {
      const text = 'file' in input ? await input.file.text() : JSON.stringify(input.draft);
      return billConversionApi.validateFile(text);
    },
    onSuccess: async (verified, input) => {
      const { number, name, rule: body, source, target } = verified;
      const active = current.current;
      if (!active?.form.current || !active.allowed || active.application !== application) return;
      if ('draft' in input) {
        // 下载只包含可移植的定义，不能把对象快照、本地 ID、试算参数或开发分组写入文件。
        const content = JSON.stringify({ number, name, rule: body }, null, 2);
        downloadDesignFile(content, number + '.conversion.json', feedback.warning);
        return;
      }
      if (application && !source.objectKey.startsWith(application + '.')) {
        feedback.warning('源单据不属于当前应用，请在对应应用或单据转换列表中新增');
        return;
      }
      if (!matchesDirectory(active.objects, verified)) {
        feedback.warning('源单据或目标单据的目录版本已变化，请刷新依赖后再导入');
        return;
      }
      const accepted = await confirm({
        type: 'warning',
        title: '导入转换规则「' + name + '」？',
        description: (
          <div>
            <div>规则编码　{number}</div>
            <div>
              源单据　{source.name}（{source.objectKey}，V{source.version}）
            </div>
            <div>
              目标单据　{target.name}（{target.objectKey}，V{target.version}）
            </div>
            <p>
              {body.mappings.length} 项映射，{body.writebacks?.length ?? 0} 项反写，
              {body.plugins.length} 项插件。{body.allowRepeat ? '允许重复下推。' : '禁止重复下推。'}
            </p>
            当前新增页的内容和试算项将被替换。确认后仍需手动保存和发布。
          </div>
        ),
        confirmText: '载入规则',
      });
      const latest = current.current;
      if (!accepted || !latest?.form.current) return;
      if (
        !latest.allowed ||
        !latest.creating ||
        latest.application !== application ||
        !matchesDirectory(latest.objects, verified)
      ) {
        feedback.warning('权限或对象版本已变化，请刷新后重新导入');
        return;
      }
      latest.apply(verified);
    },
  });
  const disabled = blocked || transfer.isPending;
  const importAction: PermissionAction = {
    key: 'import',
    label: '导入',
    disabled,
    onClick: () => picker.current?.click(),
  };
  const exportAction: PermissionAction = {
    key: 'export',
    label: '导出',
    disabled: disabled || !ready,
    onClick: () => {
      if (!rule || !form.current) return;
      const { number, name } = form.current.getFieldsValue(['number', 'name']);
      transfer.mutate({ draft: { number, name, rule } });
    },
  };
  const actions = creating ? [importAction, exportAction] : [exportAction];
  return {
    actions: allowed ? actions : [],
    pending: transfer.isPending,
    input: allowed && creating && (
      <DesignFileInput
        ref={picker}
        label="转换规则文件"
        disabled={disabled}
        onSelect={(file) => transfer.mutate({ file })}
      />
    ),
  };
}
