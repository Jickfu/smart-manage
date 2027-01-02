import { useRef } from 'react';
import { Button } from 'antd';
import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import { DesignFileInput } from './DesignFileInput';
import { useOutputRead } from './useOutputRead';
import { downloadDesignFile } from './designFile';
import type { ReportDefinition } from '../report/types';
import type { PrintTemplate } from '../billPrint/api';

type Target =
  | { kind: 'report'; model: ReportDefinition; onLoad: (definition: ReportDefinition) => void }
  | { kind: 'print'; model: PrintTemplate; onLoad: (definition: PrintTemplate) => void };

async function readText(file: File) {
  return file.text();
}

function strings(value: unknown): value is string[] {
  return Array.isArray(value) && value.every((item) => typeof item === 'string');
}

function record(value: unknown): value is Record<string, unknown> {
  return !!value && typeof value === 'object' && !Array.isArray(value);
}

/** 导入只替换未保存的设计。版本、归属和发布指针始终由当前页面及服务端决定。 */
export default function OutputDesignFiles(
  props: Target & {
    application: string;
    disabled: boolean;
    canImport: boolean;
    pending: File | undefined;
    onSelect: (file: File | undefined) => void;
  },
) {
  const fileRef = useRef<HTMLInputElement>(null);
  const feedback = useOperationFeedback();
  const loading = !!props.pending;
  const key = props.kind === 'report' ? props.model.reportKey : props.model.key;
  const name = props.kind === 'report' ? '报表' : '打印模板';
  useOutputRead(
    props.pending,
    readText,
    (text) => {
      if (!props.canImport) return;
      const document: unknown = JSON.parse(text);
      const value = record(document) && document.definition;
      if (
        !record(value) ||
        typeof value.name !== 'string' ||
        !Number.isInteger(value.sourceVersion)
      )
        throw new Error();
      const expected = props.application + '.';
      if (props.kind === 'report') {
        const lines = value.lines;
        if (
          typeof value.reportKey !== 'string' ||
          !value.reportKey.startsWith(expected) ||
          typeof value.objectKey !== 'string' ||
          !value.objectKey.startsWith(expected) ||
          !strings(value.statuses) ||
          (value.unit != null && typeof value.unit !== 'string') ||
          (lines != null &&
            (!record(lines) ||
              !strings(lines.columns) ||
              typeof lines.entryId !== 'string' ||
              !['DETAIL', 'PROGRESS', 'ALLOCATION'].includes(String(lines.mode))))
        )
          throw new Error();
        props.onLoad(value as unknown as ReportDefinition);
      } else {
        if (
          typeof value.key !== 'string' ||
          !value.key.startsWith(expected) ||
          typeof value.sourceKey !== 'string' ||
          !value.sourceKey.startsWith(expected) ||
          !['REPORT', 'BILL'].includes(String(value.purpose)) ||
          (value.widths != null &&
            (!record(value.widths) ||
              Object.values(value.widths).some(
                (weight) =>
                  typeof weight !== 'number' ||
                  !Number.isInteger(weight) ||
                  weight < 1 ||
                  weight > 12,
              ))) ||
          !strings(value.head) ||
          !strings(value.columns) ||
          !strings(value.children) ||
          !['paper', 'title', 'footer', 'watermark'].every(
            (field) => typeof value[field] === 'string',
          ) ||
          !['fontSize', 'margin', 'rowHeight'].every((field) => Number.isInteger(value[field]))
        )
          throw new Error();
        props.onLoad(value as unknown as PrintTemplate);
      }
      feedback.success('已载入' + name + '，请核对来源和字段后保存');
    },
    () => props.onSelect(undefined),
    '无法载入，请选择当前应用的' + name + ' JSON 文件',
  );
  return (
    <>
      {loading && <Button onClick={() => props.onSelect(undefined)}>取消导入</Button>}
      {props.canImport && (
        <>
          <DesignFileInput
            ref={fileRef}
            label={name + '文件'}
            disabled={props.disabled || loading}
            onSelect={(file) => {
              if (!props.disabled && !loading) props.onSelect(file);
            }}
          />
          <Button
            disabled={props.disabled}
            loading={loading}
            onClick={() => fileRef.current?.click()}
          >
            导入设计
          </Button>
        </>
      )}
      <Button
        disabled={props.disabled || loading || !key.split('.')[2]}
        onClick={() =>
          downloadDesignFile(
            JSON.stringify(
              { ...(props.kind === 'print' ? { version: 0 } : {}), definition: props.model },
              null,
              2,
            ),
            key + '.' + props.kind + '.json',
            feedback.warning,
          )
        }
      >
        导出设计
      </Button>
    </>
  );
}
