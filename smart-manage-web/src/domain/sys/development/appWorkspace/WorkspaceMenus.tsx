import { useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import { Button, Flex, Segmented, Spin, Tag } from 'antd';
import type { ColumnsType } from 'antd/es/table';
import {
  allMenus as root,
  useMenuCompilation,
  type WorkspaceMenuProps,
} from './useMenuCompilation';
import { getBlockingQueryError, isInitialQueryPending } from '@/api/queryErrorFeedback';
import { RequestErrorState } from '@/domain/common/component/RequestErrorState';
import type { PageAction } from '@/domain/common/page/command/pageActions';
import { useEditSnapshot } from '@/domain/common/page/edit/useEditSnapshot';
import ListPage from '@/domain/common/page/list/ListPage';
import ListTree from '@/domain/common/page/list/ListTree';
import ListTreePanel from '@/domain/common/page/list/ListTreePanel';
import { publishedPage } from '@/domain/common/registry/componentRegistry';
import { getMenuEntries } from '@/domain/common/registry/menuEntries';
import { appWorkspaceApi } from './api';
import { moveMenu, peers, type MenuCompilation, type MenuItem } from './menuCompilation';
import { appWorkspaceAccess } from './permissions';
import WorkspaceMenuDialog from './WorkspaceMenuDialog';
import WorkspaceMenuPreview from './WorkspaceMenuPreview';

function navigationTree(items: MenuItem[]) {
  return [
    {
      key: root,
      title: '全部菜单',
      children: peers(items).map((row) => ({
        key: row.menu.number,
        title: row.menu.name,
        children:
          row.menu.level === 0
            ? peers(items, row.menu.number).map((child) => ({
                key: child.menu.number,
                title: child.menu.name,
              }))
            : undefined,
      })),
    },
  ];
}

export default function WorkspaceMenus(props: WorkspaceMenuProps) {
  const { scope, active, application } = props;
  const query = useQuery({
    queryKey: [...scope, 'navigation', application],
    queryFn: ({ signal }) => appWorkspaceApi.menus(application, signal),
    staleTime: 0,
    enabled: active,
    meta: { errorPresentation: 'local-initial' },
  });
  const snapshot = useEditSnapshot(query.data);
  const error = getBlockingQueryError(query);
  if (error) return <RequestErrorState error={error} onRetry={() => void query.refetch()} />;
  if (!snapshot.data || isInitialQueryPending(query)) return <Spin />;
  return (
    <NavigationEditor
      {...props}
      data={props.draft?.data ?? snapshot.data}
      capture={snapshot.capture}
      release={snapshot.release}
      reload={async () => {
        await query.refetch({ throwOnError: true });
        snapshot.release();
      }}
    />
  );
}

function NavigationEditor(
  props: WorkspaceMenuProps & {
    data: MenuCompilation;
    capture: () => void;
    release: () => void;
    reload: () => Promise<void>;
  },
) {
  const { data, access, current, release } = props;
  const [preview, setPreview] = useState(false);
  const [keyword, setKeyword] = useState('');
  const {
    local,
    items,
    editor,
    setEditor,
    mode,
    setMode,
    selected,
    setSelected,
    shown,
    selection,
    parent,
    permissions,
    busy,
    editable,
    edit,
    update,
    reset,
    finish,
    save,
  } = useMenuCompilation(props);
  const available: MenuItem[] = data.features
    .filter((feature) => feature.visible !== false)
    .flatMap((feature) =>
      getMenuEntries(feature.featureKey, publishedPage(feature))
        .filter((entry) => !items.some((row) => row.menu.component === entry.componentKey))
        .map((entry) => ({
          menu: {
            name: entry.title,
            number: entry.componentKey,
            component: entry.componentKey,
            featureId: feature.id,
            level: 1,
            appId: current.id,
            targetType: 'INTERNAL_PAGE',
          },
          enabled: true,
        })),
    );
  // 新应用发布对象时已经登记了停用的菜单。选入时启用原菜单，保留稳定编码、权限与 ID。
  const candidates = [
    ...items.filter((item) => !item.enabled && item.menu.targetType === 'INTERNAL_PAGE'),
    ...available,
  ];
  const visible =
    mode === 'available'
      ? candidates
      : selection
        ? selection.menu.level === 0
          ? [selection, ...peers(shown, selected)]
          : [selection]
        : peers(shown).flatMap((row) =>
            row.menu.level === 0 ? [row, ...peers(shown, row.menu.number)] : [row],
          );
  const filtered = visible.filter((row) =>
    [row.menu.name, row.menu.number, row.menu.component].some((text) =>
      text?.toLowerCase().includes(keyword.toLowerCase()),
    ),
  );
  function toggle(row: MenuItem) {
    update(items.map((item) => (item === row ? { ...row, enabled: !row.enabled } : item)));
  }
  function add(row: MenuItem) {
    if (!row.enabled) {
      toggle(row);
      setMode('draft');
      setSelected(row.menu.number);
      return;
    }
    edit({
      level: 1,
      featureId: row.menu.featureId,
      title: row.menu.name,
      component: row.menu.component,
      parentNumber: parent,
    });
  }
  function move(row: MenuItem, sibling: MenuItem, after: boolean) {
    update(moveMenu(items, row.menu.number, row.parentNumber ?? null, sibling.menu.number, after));
  }
  function remove(row: MenuItem) {
    if (selected === row.menu.number) setSelected(root);
    update(items.filter((item) => item !== row));
  }
  const groupNames = new Map(
    shown.filter((row) => row.menu.level === 0).map((row) => [row.menu.number, row.menu.name]),
  );
  const features = new Map(data.features.map((row) => [row.id, row]));
  const installed = new Set(data.installedMenuIds);
  const columns: ColumnsType<MenuItem> = [
    {
      title: mode === 'available' ? '组件编码' : '编码',
      width: 178,
      ellipsis: true,
      render: (_, row) =>
        editable ? (
          <Button
            type="link"
            size="small"
            title={row.menu.number}
            onClick={() => edit({ item: row, level: row.menu.level })}
          >
            {row.menu.number}
          </Button>
        ) : mode === 'available' ? (
          row.menu.component
        ) : (
          row.menu.number
        ),
    },
    { title: '名称', ellipsis: true, render: (_, row) => row.menu.name },
    {
      title: '所属功能',
      width: 140,
      ellipsis: true,
      render: (_, row) =>
        features.get(row.menu.featureId ?? '')?.name ?? (row.menu.level === 0 ? '分组' : '—'),
    },
  ];
  if (mode === 'available') {
    if (access.saveMenus)
      columns.push({
        title: '操作',
        // 按钮始终完整显示，避免操作被省略。
        ellipsis: false,
        width: 94,
        render: (_, row) => (
          <Button type="link" size="small" disabled={data.stale || busy} onClick={() => add(row)}>
            {row.enabled ? '添加' : '启用'}
          </Button>
        ),
      });
  } else {
    columns.push(
      {
        title: '所属分组',
        width: 122,
        ellipsis: true,
        render: (_, row) => (row.parentNumber ? groupNames.get(row.parentNumber) : '应用根级'),
      },
      {
        title: '入口权限',
        width: 180,
        ellipsis: true,
        render: (_, row) => {
          const permission = permissions.get(row.menu.permissionId ?? '');
          if (!permission) return <Tag color="red">权限已失效</Tag>;
          return (
            <>
              {permission.assigned === false && <Tag color="orange">未分配</Tag>}
              {permission.name}
            </>
          );
        },
      },
      {
        title: '入口来源',
        ellipsis: true,
        width: 108,
        render: (_, { menu }) => {
          if (menu.id && installed.has(menu.id)) return '方案安装';
          const feature = features.get(menu.featureId ?? '');
          const objectKey = feature?.billObjectKey ?? feature?.reportKey;
          return objectKey &&
            objectKey.split('.')[2] === menu.number &&
            menu.component === objectKey.replaceAll('.', '/')
            ? feature?.reportKey
              ? '报表默认入口'
              : '对象默认入口'
            : '本地维护';
        },
      },
      {
        title: '目标',
        width: 172,
        ellipsis: true,
        render: (_, { menu }) => menu.component ?? menu.externalUrl ?? '—',
      },
      {
        title: '状态',
        ellipsis: true,
        width: 82,
        render: (_, row) => (
          <Tag color={row.enabled ? 'green' : 'default'}>{row.enabled ? '启用' : '停用'}</Tag>
        ),
      },
    );
    // 调序与左树的拖动等价，保留逐行操作便于连续移动，查看已应用菜单时不显示编辑工具。
    if (access.saveMenus && mode === 'draft')
      columns.push({
        title: '操作',
        // 按钮始终完整显示，避免操作被省略。
        ellipsis: false,
        width: 214,
        render: (_, row) => {
          const siblings = peers(shown, row.parentNumber);
          const index = siblings.indexOf(row);
          const previous = siblings[index - 1];
          const next = siblings[index + 1];
          return (
            <Flex>
              <Button
                type="link"
                size="small"
                disabled={!editable || !previous}
                onClick={() => previous && move(row, previous, false)}
              >
                上移
              </Button>
              <Button
                type="link"
                size="small"
                disabled={!editable || !next}
                onClick={() => next && move(row, next, true)}
              >
                下移
              </Button>
              <Button type="link" size="small" disabled={!editable} onClick={() => toggle(row)}>
                {row.enabled ? '停用' : '启用'}
              </Button>
              {!row.menu.id && (
                <Button
                  type="link"
                  danger
                  size="small"
                  disabled={
                    !editable || shown.some((item) => item.parentNumber === row.menu.number)
                  }
                  onClick={() => remove(row)}
                >
                  移除
                </Button>
              )}
            </Flex>
          );
        },
      });
  }

  const actions: PageAction<'refresh'>[] = [];
  const editing = mode === 'draft' && access.saveMenus;
  if (editing) {
    actions.push(
      { key: 'group', label: '新建分组', disabled: !editable, onClick: () => edit({ level: 0 }) },
      {
        key: 'page',
        label: '添加页面',
        disabled: !editable,
        onClick: () => edit({ level: 1, parentNumber: parent }),
      },
      { key: 'saveDraft', label: '保存草稿', disabled: !local?.length || !editable, onClick: save },
    );
  }
  if (mode === 'draft' && access.applyMenus) {
    actions.push({
      key: 'apply',
      label: '应用菜单',
      disabled: !data.id || !!local || data.stale || busy,
      onClick: () => finish(true),
    });
  }
  actions.push(
    { key: 'preview', label: '预览菜单', disabled: busy, onClick: () => setPreview(true) },
    { builtin: 'refresh' },
  );
  if (editing) {
    actions.push({
      key: 'discardDraft',
      label: '放弃草稿',
      danger: true,
      disabled: !data.id || busy,
      onClick: () => finish(false),
    });
  }
  return (
    <>
      <ListPage<MenuItem>
        title="应用开发"
        access={appWorkspaceAccess}
        columns={columns}
        dataSource={filtered}
        rowKey={(row) => row.menu.number}
        showPagination={false}
        total={filtered.length}
        loading={busy}
        onQuickSearch={setKeyword}
        quickSearchKeyword={keyword}
        quickSearchPlaceholder="搜索菜单名称、编码或组件"
        toolbarContext={
          <Flex align="center" gap={8}>
            <Segmented
              value={mode}
              onChange={setMode}
              options={[
                { label: '当前编排', value: 'draft' },
                { label: '可添加页面', value: 'available' },
                { label: '已应用菜单', value: 'live' },
              ]}
            />
            {(local || data.id) && (
              <Tag color={data.stale ? 'red' : 'orange'}>
                {data.stale ? '目录已变化' : local ? '未保存' : '待应用'}
              </Tag>
            )}
          </Flex>
        }
        tableNotice={
          data.stale
            ? {
                key: 'stale',
                type: 'warning',
                title: '已应用菜单有变化，请比对后放弃旧草稿，重新编排。',
              }
            : undefined
        }
        onRefresh={reset}
        toolbarActions={actions}
        treePanel={
          <ListTreePanel header="应用导航">
            <ListTree
              blockNode
              virtual={false}
              showLine={false}
              defaultExpandAll
              treeData={navigationTree(shown)}
              selectedKeys={[selection ? selected : root]}
              onSelect={(keys) => setSelected(String(keys[0] ?? root))}
              draggable={editable ? { nodeDraggable: (node) => node.key !== root } : false}
              allowDrop={({ dragNode, dropNode, dropPosition }) => {
                const target = items.find((row) => row.menu.number === dropNode.key);
                const source = items.find((row) => row.menu.number === dragNode.key);
                if (!target) return dropNode.key === root && dropPosition === 0;
                if (!dropPosition) return target.menu.level === 0 && source?.menu.level === 1;
                return source?.menu.level === 1 || !target.parentNumber;
              }}
              onDrop={(info) => {
                const target = items.find((row) => row.menu.number === info.node.key);
                const number = String(info.dragNode.key);
                if (!info.dropToGap || !target) {
                  update(moveMenu(items, number, target?.menu.number ?? null));
                  return;
                }
                const after = info.dropPosition > Number(info.node.pos.split('-').at(-1));
                update(
                  moveMenu(items, number, target.parentNumber ?? null, target.menu.number, after),
                );
              }}
            />
          </ListTreePanel>
        }
      />
      {editor && (
        <WorkspaceMenuDialog
          current={current}
          compilation={data}
          items={items}
          editor={editor}
          close={() => {
            setEditor(undefined);
            if (!local) release();
          }}
          save={(entry) => {
            setMode('draft');
            setSelected(entry.menu.number);
            setEditor(undefined);
            update(
              editor.item
                ? items.map((row) => (row === editor.item ? entry : row))
                : [...items, entry],
            );
          }}
        />
      )}
      {preview && (
        <WorkspaceMenuPreview items={items} live={data.live} close={() => setPreview(false)} />
      )}
    </>
  );
}
