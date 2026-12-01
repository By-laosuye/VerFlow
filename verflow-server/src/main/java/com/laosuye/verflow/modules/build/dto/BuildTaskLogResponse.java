package com.laosuye.verflow.modules.build.dto;

/** 按偏移量读取的增量构建日志。 @author laosuye */
public record BuildTaskLogResponse(long offset, long nextOffset, boolean finished, String content) { }
