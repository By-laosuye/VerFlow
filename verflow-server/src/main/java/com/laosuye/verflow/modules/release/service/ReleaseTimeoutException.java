package com.laosuye.verflow.modules.release.service;

/**
 * 发布执行超过整体时限时抛出的受控异常。
 * 执行器捕获后把申请置为超时,已开始主机保留现场,不触发自动回滚。
 *
 * @author laosuye
 */
public class ReleaseTimeoutException extends RuntimeException {

    /** 使用具体超时原因构造,原因内容仅包含超时时长说明。 */
    public ReleaseTimeoutException(String message) {
        super(message);
    }
}
