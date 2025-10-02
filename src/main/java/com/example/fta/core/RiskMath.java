package com.example.fta.core;
import com.example.fta.trade.Side;

public final class RiskMath {
    private RiskMath() {}
    public static double computeR(Side side, double entry, double stop, double exit) {
        double riskPerUnit = Math.abs(entry - stop);
        if (riskPerUnit == 0) return 0;
        return side == Side.LONG ? (exit - entry) / (entry - stop) : (entry - exit) / (stop - entry);
    }
    public static double round2(double v){ return Math.round(v * 100.0) / 100.0; }
}
