package com.laosuye.verflow.modules.release.service;

/**
 * 发布执行被取消时抛出的受控异常。
 * 执行器捕获后把未开始主机标记为已取消,并将申请置为已取消,不作为失败处理。
 *
 * @author laosuye
 */
public class ReleaseCancelledException extends RuntimeException {

    /** 使用固定取消原因构造,取消原因不包含任何主机凭证或路径信息。 */
    public ReleaseCancelledException() {
        super("发布已取消");
    }

    /** 使用具体取消原因构造,用于在线打包被取消等场景。 */
    public ReleaseCancelledException(String message) {
        super(message);
    }
}
