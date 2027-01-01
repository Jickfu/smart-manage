import { Form, Input } from 'antd';
import { FormFieldCell } from '@/domain/common/page/edit/FormFieldLayout';
import type { entityTables } from './templateLibrary';

export function EntityTableFields({
  details,
  showErrors,
  disabled,
  onChange,
}: {
  details: ReturnType<typeof entityTables>;
  showErrors: boolean;
  disabled?: boolean;
  onChange: (id: string, value: string) => void;
}) {
  return details.map((section) => (
    <FormFieldCell key={section.id} fullWidth>
      <Form.Item
        className="sm-edit-field-content"
        label={section.name + '表名'}
        required
        validateStatus={showErrors && section.error ? 'error' : undefined}
        help={showErrors ? section.error : undefined}
      >
        <Input
          aria-label={section.name + '表名'}
          maxLength={50}
          placeholder="随主表和分录编码生成"
          value={section.target}
          disabled={disabled}
          onChange={(event) => onChange(section.id, event.target.value)}
        />
      </Form.Item>
    </FormFieldCell>
  ));
}
