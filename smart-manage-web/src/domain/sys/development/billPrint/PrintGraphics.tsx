import { useRef } from 'react';
import { Button, Flex, Select, Typography } from 'antd';
import BarcodeOutlined from '@ant-design/icons/BarcodeOutlined';
import QrcodeOutlined from '@ant-design/icons/QrcodeOutlined';
import type { ReportColumn } from '../report/types';
import type { PrintTemplate } from './api';
import { logoHint } from './graphics';

type Props = {
  model: PrintTemplate;
  update: (patch: Partial<PrintTemplate>) => void;
  locked: boolean;
};

export function CodeFields({ model, update, locked, head }: Props & { head: ReportColumn[] }) {
  const options = [
    { value: '$number', label: '单据编号' },
    ...head
      .filter((field) => model.head.includes(field.id))
      .map((field) => ({ value: field.id, label: field.name })),
  ];
  return (
    <>
      {(['barcodeField', 'qrField'] as const).map((key) => {
        const title = key === 'barcodeField' ? '条码 · Code 128' : '二维码';
        return (
          <label key={key}>
            {title}
            <Select
              aria-label={title}
              disabled={locked}
              allowClear
              placeholder="不打印"
              options={options}
              value={model[key]}
              onChange={(field) => update({ [key]: field })}
            />
          </label>
        );
      })}
    </>
  );
}

export function CodePreview({ model, head }: Pick<Props, 'model'> & { head: ReportColumn[] }) {
  function name(id: string) {
    return id === '$number'
      ? '单据编号'
      : (head.find((field) => field.id === id)?.name ?? '字段失效');
  }
  if (!model.barcodeField && !model.qrField) return null;
  return (
    <Flex align="center" justify="space-between" gap="small" wrap>
      {model.barcodeField && (
        <span>
          <BarcodeOutlined /> 条码 · {name(model.barcodeField)}
        </span>
      )}
      {model.qrField && (
        <span>
          <QrcodeOutlined /> 二维码 · {name(model.qrField)}
        </span>
      )}
    </Flex>
  );
}

export function LogoField({
  model,
  locked,
  update,
  reading,
  onSelect,
}: Props & { reading: boolean; onSelect: (file: File) => void }) {
  const ref = useRef<HTMLInputElement>(null);
  return (
    <>
      <Flex gap="small" align="center">
        <input
          hidden
          type="file"
          ref={ref}
          accept="image/png,.png"
          aria-label="上传页眉图片"
          disabled={locked}
          onChange={(event) => {
            const file = event.target.files?.[0];
            event.target.value = '';
            if (file && !locked) onSelect(file);
          }}
        />
        <Button disabled={locked} loading={reading} onClick={() => ref.current?.click()}>
          {model.logoPng ? '更换页眉图片' : '添加页眉图片'}
        </Button>
        {model.logoPng && (
          <Button
            type="link"
            danger
            disabled={locked}
            onClick={() => update({ logoPng: undefined })}
          >
            移除
          </Button>
        )}
      </Flex>
      <Typography.Text type="secondary">{logoHint}</Typography.Text>
    </>
  );
}
