package sm.domain.sys.base.user.service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import sm.domain.sys.base.fileartifact.contract.FileArtifactReference;
import sm.domain.sys.base.fileartifact.contract.FileArtifactRegistrar;
import sm.domain.sys.base.fileartifact.contract.PreparedFileArtifact;
import sm.domain.sys.base.org.contract.OrgReference;
import sm.domain.sys.base.user.mapper.UserImportReceiptMapper;
import sm.domain.sys.base.user.model.entity.UserImportReceiptEntity;
import sm.domain.sys.base.user.model.form.UserSaveForm;
import sm.domain.sys.base.user.model.vo.UserImportResultVO;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

/** 用户 Excel 导入批次的唯一数据库事务所有者。 */
@Service
@RequiredArgsConstructor
@Transactional(rollbackFor = Exception.class)
class UserImportTxService {
    private final UserWriter userWriter;
    private final FileArtifactRegistrar fileArtifactRegistrar;
    private final UserImportReceiptMapper receipts;
    private final JsonMapper jsonMapper;

    /** 清除过期明细时保留身份和统计，避免延迟重放旧请求时再次写用户。 */
    void summarizeExpired() {
        for (var receipt : receipts.lockExpired()) {
            var original = progress(receipt);
            receipt.setSummarized(true);
            store(receipt, new UserImportResultVO(false, List.of(), original.total(), original.success(),
                    original.total() - original.success(), List.of(), List.of("导入明细已过期，仅保留统计结果"),
                    List.of(), null));
        }
    }

    boolean reserve(String requestId, Long ownerId, String digest, int total, List<String> errors) {
        var receipt = new UserImportReceiptEntity();
        receipt.setId(IdWorker.getId());
        receipt.setOwnerUserId(ownerId);
        receipt.setRequestId(requestId);
        receipt.setRequestDigest(digest);
        receipt.setResultJson(jsonMapper.writeValueAsString(new UserImportResultVO(
                true, List.of(), total, 0, 0, errors, List.of(), List.of(), null)));
        return receipts.reserve(receipt) == 1;
    }

    BatchCommitResult commitBatch(List<UserSaveForm> forms, PreparedFileArtifact preparedCredentialFile,
            String requestId, String rowLabel, Map<String, OrgReference> preflightOrgs) {
        // 批次、用户、凭据制品要么同时可见，要么一起回滚。先锁回执，避免与中断结算交错。
        var receipt = receipts.lock(requestId);
        var previous = progress(receipt);
        if (!previous.pending() || previous.committedRows().contains(rowLabel)) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "导入批次已处理，请查询导入结果");
        }
        List<Long> savedIds = userWriter.saveBatch(forms, preflightOrgs);
        FileArtifactReference credentialFile = preparedCredentialFile == null
                ? null
                : fileArtifactRegistrar.registerPrepared(preparedCredentialFile);
        var credentialFiles = new ArrayList<>(previous.credentialFiles());
        if (credentialFile != null) {
            credentialFiles.add(credentialFile);
        }
        var labels = new ArrayList<>(previous.committedRows());
        labels.add(rowLabel);
        store(receipt, new UserImportResultVO(true, labels, previous.total(), previous.success() + savedIds.size(),
                0, previous.errors(), previous.warnings(), credentialFiles, null));
        return new BatchCommitResult(savedIds, credentialFile);
    }

    /** 事务返回异常时在另一事务等到原事务释放锁，确认原批次是否已经提交再处理物理文件。 */
    UserImportResultVO inspectCommit(String requestId) {
        return progress(receipts.lock(requestId));
    }

    void finish(String requestId, UserImportResultVO result) {
        var receipt = receipts.lock(requestId);
        var previous = progress(receipt);
        if (!previous.pending() || result.pending() || previous.success() != result.success()
                || !previous.committedRows().equals(result.committedRows())
                || !previous.credentialFiles().stream().map(FileArtifactReference::id).toList()
                        .equals(result.credentialFiles().stream().map(FileArtifactReference::id).toList())) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "导入已结算或批次结果不一致，请查询导入结果");
        }
        store(receipt, result);
    }

    /** 异常退出后查询历史回执才结算，锁内重新检查进度，不能把仍在执行的批次判为失败。 */
    UserImportResultVO finishInterrupted(String requestId) {
        var receipt = receipts.lock(requestId);
        var previous = progress(receipt);
        if (!previous.pending() || !receipt.getUpdateTime().isBefore(LocalDateTime.now().minusMinutes(15))) {
            return previous;
        }
        return complete(receipt, previous, previous.errors(),
                List.of("导入中断，仅已提交的批次生效。请按已提交行号核对后另行导入剩余数据。"), null);
    }

    private UserImportResultVO complete(UserImportReceiptEntity receipt, UserImportResultVO previous,
            List<String> errors, List<String> warnings, FileArtifactReference errorFile) {
        var result = new UserImportResultVO(false, previous.committedRows(), previous.total(), previous.success(),
                previous.total() - previous.success(), errors, warnings, previous.credentialFiles(), errorFile);
        store(receipt, result);
        return result;
    }

    private UserImportResultVO progress(UserImportReceiptEntity receipt) {
        if (receipt == null) {
            throw new BizException(ResultEnum.NOT_FOUND, "未找到导入回执");
        }
        return jsonMapper.readValue(receipt.getResultJson(), UserImportResultVO.class);
    }

    private void store(UserImportReceiptEntity receipt, UserImportResultVO result) {
        receipt.setResultJson(jsonMapper.writeValueAsString(result));
        receipt.setUpdateTime(LocalDateTime.now());
        if (receipts.updateById(receipt) != 1) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "导入回执已变化，请重新查询结果");
        }
    }

    record BatchCommitResult(List<Long> savedIds,
            FileArtifactReference credentialFile) {
    }
}
