package sm.domain.sys.development.billconversion.converter;

import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

import sm.domain.sys.development.billconversion.model.entity.BillConversionEntity;
import sm.domain.sys.development.billconversion.model.form.ConversionRuleForm;
import sm.domain.sys.development.billconversion.model.vo.ConversionFileVO;
import sm.domain.sys.development.billconversion.model.vo.ConversionVO;
import sm.domain.sys.development.billdesign.contract.BillDescriptor;
import sm.infrastructure.mapping.SmMapperConfig;

@Mapper(config = SmMapperConfig.class)
public interface BillConversionConverter {
    default ConversionVO toSummary(BillConversionEntity entity) {
        return toVO(entity, null, null, null, null);
    }

    // 规则自身的名称和并发版本与源、目标单据的同名属性相互独立。
    @Mapping(target = "name", source = "entity.name")
    @Mapping(target = "number", source = "entity.number")
    @Mapping(target = "rule", source = "rule")
    @Mapping(target = "released", source = "released")
    @Mapping(target = "version", source = "entity.version")
    ConversionVO toVO(BillConversionEntity entity, ConversionRuleForm rule,
            BillDescriptor sourceSnapshot, BillDescriptor targetSnapshot, ConversionFileVO released);
}
