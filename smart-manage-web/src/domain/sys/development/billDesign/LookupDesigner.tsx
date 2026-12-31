import { useState } from 'react';
import { Button, Checkbox, Flex, Input, Tree } from 'antd';
import { beijingNow, DATE_FORMAT } from '@/domain/common/component/beijingTime';
import BillTable from '../billRuntime/BillTable';
import { sample } from '../billRuntime/billSample';
import type { BillDefinition } from '../billRuntime/types';
import DesignerWorkspace from './DesignerWorkspace';
import PanelGroups from './PanelGroups';
import Property from './Property';
import { fieldTypes } from './model';
import { lookupCandidate } from './masterData';
import { structures } from '../billRuntime/masterLabels';

interface Props {
  definition: BillDefinition;
  onChange: (ids: string[]) => void;
}

/** 选择列和维护列独立。勾选只开放候选显示所需的字段，不能自动写入消费方单据。 */
export default function LookupDesigner({ definition, onChange }: Props) {
  const [search, setSearch] = useState('');
  const [selected, select] = useState('');
  const { lookupFields, structure } = definition.masterData!;
  const candidates = definition.entities[0]!.fields.filter(lookupCandidate);
  const fields = new Map(candidates.map((field) => [field.id, field]));
  const index = lookupFields.indexOf(selected);
  const query = search.trim().toLowerCase();
  function move(direction: number) {
    const next = [...lookupFields];
    next.splice(index, 1);
    if (direction) next.splice(index + direction, 0, selected);
    else select('');
    onChange(next);
  }
  const left = (
    <aside className="sm-bd-panel">
      <div className="sm-bd-panel-body">
        <PanelGroups
          scope="lookup-fields"
          items={[
            {
              key: 'fields',
              label: '可选字段',
              children: (
                <Flex vertical gap={8}>
                  <Input
                    allowClear
                    placeholder="搜索名称或编码"
                    onChange={(event) => setSearch(event.target.value)}
                    value={search}
                  />
                  {candidates
                    .filter((field) => (field.name + ' ' + field.key).toLowerCase().includes(query))
                    .map((field) => {
                      const checked = lookupFields.includes(field.id);
                      return (
                        <Checkbox
                          key={field.id}
                          checked={checked}
                          disabled={!checked && lookupFields.length >= 20}
                          onChange={() => {
                            onChange(
                              checked
                                ? lookupFields.filter((id) => id !== field.id)
                                : [...lookupFields, field.id],
                            );
                            select(checked ? '' : field.id);
                          }}
                        >
                          {field.name} · {field.key}
                        </Checkbox>
                      );
                    })}
                  {!candidates.length && '可在表单中添加文本、数值、日期、布尔或枚举字段。'}
                </Flex>
              ),
            },
          ]}
        />
      </div>
    </aside>
  );
  const field = fields.get(selected);
  const right = (
    <aside className="sm-bd-panel">
      <div className="sm-bd-panel-body">
        <PanelGroups
          scope="lookup-properties"
          items={[
            {
              key: 'columns',
              label: '选择列',
              children: (
                <>
                  <Property title="固定列">编码、名称</Property>
                  <Property title="资料结构">
                    {structures.find((item) => item.value === structure)?.label}
                  </Property>
                  <Tree
                    blockNode
                    selectedKeys={[selected]}
                    onSelect={(keys) => select(String(keys[0] ?? ''))}
                    treeData={lookupFields.map((id) => ({
                      key: id,
                      title: fields.get(id)?.name ?? '已失效 · ' + id,
                    }))}
                  />
                </>
              ),
            },
            ...(field
              ? [
                  {
                    key: 'field',
                    label: '字段属性',
                    children: (
                      <>
                        <Property title="字段名称">{field.name}</Property>
                        <Property title="业务键">{field.key}</Property>
                        <Property title="类型">{fieldTypes[field.type]}</Property>
                      </>
                    ),
                  },
                ]
              : []),
          ]}
        />
      </div>
    </aside>
  );
  return (
    <DesignerWorkspace left={left} right={right}>
      <section className="sm-bd-middle" aria-label="选择界面">
        <div className="sm-bd-canvas-tools">
          <Flex>
            <Button type="text" disabled={index <= 0} onClick={() => move(-1)}>
              前移
            </Button>
            <Button
              type="text"
              disabled={index < 0 || index === lookupFields.length - 1}
              onClick={() => move(1)}
            >
              后移
            </Button>
            <Button type="text" disabled={index < 0} onClick={() => move(0)}>
              移除
            </Button>
          </Flex>
          额外公开 {lookupFields.length} / 20 列
        </div>
        <div className="sm-bd-canvas">
          <div className="sm-bd-list-canvas">
            <BillTable
              lookup
              definition={definition}
              preview={sample(definition, beijingNow().format(DATE_FORMAT))}
              design={{ selected: 'col:' + selected, select: (key) => select(key.slice(4)) }}
            />
          </div>
        </div>
        <nav className="sm-bd-path" aria-label="选择路径">
          <button type="button" onClick={() => select('')}>
            {definition.name}
          </button>
          {field && (
            <button type="button" onClick={() => select(field.id)}>
              {field.name}
            </button>
          )}
        </nav>
      </section>
    </DesignerWorkspace>
  );
}
