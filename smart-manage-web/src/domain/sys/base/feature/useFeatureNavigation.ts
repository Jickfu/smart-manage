import { componentKeys } from '@/domain/common/registry/componentKeys';
import { useMenuNavigation } from '@/pages/workbench/useMenuNavigation';
import type { FeatureVO } from './types';

export function useFeatureNavigation(appNumber: string, feature: FeatureVO, onClose: () => void) {
  const navigate = useMenuNavigation(appNumber);
  return (target: 'menu' | 'permission') => {
    const open = navigate(target, componentKeys[target]);
    if (!open) return;
    return () => {
      if (open({ featureId: feature.id, featureName: feature.name })) onClose();
    };
  };
}
