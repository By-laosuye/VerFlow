package com.laosuye.verflow.modules.release.service;

import com.laosuye.verflow.modules.release.enums.ReleaseHostStep;
import com.laosuye.verflow.modules.release.enums.ReleaseStep;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * 发布步骤跟踪器:把多台主机各自所处的受控步骤聚合为全局当前步骤。
 * 取“进度最慢的那台主机所处步骤”作为全局步骤,因此只有当全部主机都完成某步骤并进入下一步骤后,
 * 全局步骤才会推进;上传、停止、启动等耗时步骤在真正完成前会持续显示为执行中。
 * 串行调度时后开始的主机不会让全局进度回退,进度条只前进不后退。
 *
 * @author laosuye
 */
public final class ReleaseStepTracker implements ReleaseHostStepListener {

    /** 本次发布的目标主机数量。 */
    private final int hostCount;
    /** 步骤变化回调,由发布执行服务写库并记录日志。 */
    private final Consumer<ReleaseStep> onStepChanged;
    /** 每台主机当前所处的全局步骤,按主机主键记录。 */
    private final Map<Long, ReleaseStep> hostCurrentSteps = new HashMap<>();
    /** 当前已上报的全局步骤,用于避免重复写库。 */
    private ReleaseStep current;

    /**
     * 创建步骤跟踪器。
     *
     * @param hostCount 目标主机数量
     * @param onStepChanged 步骤变化回调
     */
    public ReleaseStepTracker(int hostCount, Consumer<ReleaseStep> onStepChanged) {
        this.hostCount = Math.max(hostCount, 1);
        this.onStepChanged = onStepChanged == null ? step -> { } : onStepChanged;
    }

    /**
     * 显式指定当前步骤,用于主机调度前的准备阶段。
     * 只在比当前步骤更靠后时推进,避免覆盖已经前进的进度。
     *
     * @param step 全局步骤
     */
    public synchronized void reset(ReleaseStep step) {
        if (step == null) return;
        if (current != null && indexOf(step) <= indexOf(current)) return;
        publish(step);
    }

    @Override
    public synchronized void onHostStep(Long hostId, ReleaseHostStep step) {
        ReleaseStep mapped = ReleaseStep.fromHostStep(step);
        if (mapped == null) return;
        if (hostId != null) hostCurrentSteps.put(hostId, mapped);
        int slowestIndex = slowestIndex();
        ReleaseStep candidate = ReleaseStep.hostSteps().get(slowestIndex);
        // 串行时后开始的主机处于靠前步骤,不能让已经展示的全局进度回退
        if (current != null && indexOf(candidate) < indexOf(current)) candidate = current;
        publish(candidate);
    }

    /**
     * 计算进度最慢的主机所处步骤下标。
     * 尚未上报步骤的主机视为停留在第一个主机步骤,避免全局进度先于实际执行。
     */
    private int slowestIndex() {
        List<ReleaseStep> order = ReleaseStep.hostSteps();
        int slowest = order.size() - 1;
        for (ReleaseStep step : hostCurrentSteps.values()) {
            slowest = Math.min(slowest, Math.max(0, indexOf(step)));
        }
        // 已调度但尚未上报步骤的主机按第一个主机步骤计算
        if (hostCurrentSteps.size() < hostCount) slowest = 0;
        return slowest;
    }

    /** 计算全局步骤在主机阶段中的顺序下标。 */
    private int indexOf(ReleaseStep step) {
        int index = ReleaseStep.hostSteps().indexOf(step);
        return index < 0 ? 0 : index;
    }

    /** 步骤变化时回调一次,相同步骤不重复通知。 */
    private void publish(ReleaseStep step) {
        if (step == null || step == current) return;
        current = step;
        onStepChanged.accept(step);
    }
}
