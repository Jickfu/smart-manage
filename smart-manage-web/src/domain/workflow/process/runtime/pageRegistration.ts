import { lazy } from 'react';
import { definePageRegistrations } from '@/domain/common/registry/componentRegistry';

export default definePageRegistrations([
  {
    componentKey: 'workflow/process/instance',
    featureKey: 'workflow/process/instance',
    title: '流程实例',
    pageType: 'LIST',
    component: lazy(() => import('./InstanceListPage')),
  },
  {
    componentKey: 'workflow/process/instance/detail',
    featureKey: 'workflow/process/instance',
    title: '流程实例',
    pageType: 'EDIT',
    component: lazy(() => import('./InstanceDetailPage')),
  },
  {
    componentKey: 'workflow/process/history',
    featureKey: 'workflow/process/history',
    title: '历史流程',
    pageType: 'LIST',
    component: lazy(() => import('./HistoryListPage')),
  },
  {
    componentKey: 'workflow/process/log',
    featureKey: 'workflow/process/log',
    title: '流转日志',
    pageType: 'LIST',
    component: lazy(() => import('./LogListPage')),
  },
  {
    componentKey: 'workflow/process/task-monitor',
    featureKey: 'workflow/process/task-monitor',
    title: '任务监控',
    pageType: 'LIST',
    component: lazy(() => import('./TaskMonitorPage')),
  },
  {
    componentKey: 'workflow/process/notice',
    featureKey: 'workflow/process/notice',
    title: '消息投递记录',
    pageType: 'LIST',
    component: lazy(() => import('./notice/NoticeList')),
  },
]);
