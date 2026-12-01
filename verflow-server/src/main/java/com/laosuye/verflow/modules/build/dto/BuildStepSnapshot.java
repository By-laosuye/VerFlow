package com.laosuye.verflow.modules.build.dto;

import java.util.List;

/** 受控构建步骤快照，参数保持数组形式且不包含 Shell 文本。 @author laosuye */
public record BuildStepSnapshot(Integer stepOrder, String stepName, String operationType, List<String> arguments,
        String workingDirectory, Integer timeoutSeconds) { }
