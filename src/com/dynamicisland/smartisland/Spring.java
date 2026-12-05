package com.dynamicisland.smartisland;

/**
 * 阻尼弹簧动画引擎（半隐式欧拉积分）。
 * 提供 iOS 灵动岛标志性的“回弹/液体感”。
 */
public class Spring {
    public double position;
    public double velocity;
    public double target;
    /** 刚度 */
    public double stiffness = 260.0;
    /** 阻尼系数 */
    public double damping = 24.0;
    /** 初速度加成，用于入场弹跳 */
    public double initialVelocity = 0.0;

    private boolean settled = true;

    public Spring(double v) {
        position = v; target = v;
    }

    public void setTarget(double t) {
        if (target != t) { target = t; settled = false; }
    }

    public void jumpTo(double v) {
        position = v; target = v; velocity = 0; settled = true;
    }

    /** 注入一次初速度（如展开时的“甩出”感） */
    public void kick(double v) {
        velocity += v;
        settled = false;
    }

    /** 重新开始动画并注入初速度 */
    public void retarget(double t, double initVel) {
        target = t; initialVelocity = initVel;
        velocity = initVel;
        settled = false;
    }

    /** @return 是否已收敛 */
    public boolean step(double dt) {
        if (settled) return true;
        // 子步积分，保证稳定性
        int steps = Math.max(1, (int) Math.ceil(dt / 0.008));
        double h = dt / steps;
        for (int i = 0; i < steps; i++) {
            double f = -stiffness * (position - target) - damping * velocity;
            velocity += f * h;
            position += velocity * h;
        }
        if (Math.abs(position - target) < 0.35 && Math.abs(velocity) < 12.0) {
            position = target; velocity = 0; settled = true;
        }
        return settled;
    }

    public boolean isSettled() { return settled; }

    /** 速度比例，用于挤压拉伸（squash & stretch） */
    public double stretch(double factor) {
        return Math.min(0.32, Math.abs(velocity) * factor);
    }
}
