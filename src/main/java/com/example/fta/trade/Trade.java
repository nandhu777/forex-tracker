package com.example.fta.trade;

import jakarta.persistence.*;
import lombok.Data;

import java.time.Instant;

@Data
@Entity
@Table(name = "trades")
public class Trade {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private String pair;

    @Enumerated(EnumType.STRING)
    private Side side;

    private Instant openedAt;
    private Instant closedAt;

    private double riskPct;
    private double riskAmount;

    private double entryPrice;
    private double stopPrice;

    private Double takeProfit; // nullable
    private Double exitPrice;  // nullable
    private Double rMultiple;  // nullable
    private Double pnl;        // nullable

    @Enumerated(EnumType.STRING)
    private Status status;

    private boolean archived;

    @Column(length=1000)
    private String note;

    private Double units;


}
