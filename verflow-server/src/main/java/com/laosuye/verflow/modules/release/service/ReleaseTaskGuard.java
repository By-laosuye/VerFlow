package com.laosuye.verflow.modules.release.service;

/**
 * 发布执行中止检查点。
 * 执行引擎在每台主机开始前、每个受控步骤开始前调用,命中取消标记或整体超时时抛出对应异常,
 * 使远端操作尽快收敛,避免继续变更目标主机。
 *
 * @author laosuye
 */
@FunctionalInterface
public interface ReleaseTaskGuard {

    /**
     * 检查是否已请求取消或已超过整体时限。
     *
     * @throws ReleaseCancelledException 收到取消请求
     * @throws ReleaseTimeoutException 超过整体执行时限
     */
    void checkAborted();
}
