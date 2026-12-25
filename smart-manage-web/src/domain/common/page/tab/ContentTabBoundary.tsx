import { Component } from 'react';
import type { ErrorInfo, ReactNode } from 'react';

interface BoundaryProps {
  children: ReactNode;
  onError?: () => void;
  onRecovered?: () => void;
  fallback: ReactNode;
}

interface BoundaryState {
  failed: boolean;
}

/** 只隔离单页的渲染错误，关闭守卫和风险提示由所属容器管理。 */
export class ContentTabBoundary extends Component<BoundaryProps, BoundaryState> {
  state: BoundaryState = { failed: false };

  static getDerivedStateFromError(): BoundaryState {
    return { failed: true };
  }

  componentDidCatch(error: Error, errorInfo: ErrorInfo) {
    console.error('[ContentTabErrorBoundary] 页签渲染失败', error, errorInfo);
    this.props.onError?.();
  }

  componentWillUnmount() {
    if (this.state.failed) this.props.onRecovered?.();
  }

  render() {
    return this.state.failed ? this.props.fallback : this.props.children;
  }
}
