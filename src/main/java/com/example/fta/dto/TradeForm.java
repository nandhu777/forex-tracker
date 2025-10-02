package com.example.fta.dto;
import com.example.fta.trade.Side;
import lombok.Data;

@Data
public class TradeForm {
    public String timestamp;       // "yyyy-MM-dd'T'HH:mm"
    public String pair;
    public Side side;
    public double riskPct;
    public double entry;
    public double stop;
    public Double takeProfit;
    public Double units;
    public String note;
}
