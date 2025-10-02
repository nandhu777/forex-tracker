package com.example.fta.state;

import jakarta.persistence.*;
import lombok.Data;

@Data
@Entity @Table(name = "account_state")
public class AccountState {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private String accountCurrency = "USD";
    private double startingBalance = 10000.0;

    // NEW FIELDS
    private String provider;          // e.g., "FundedNext"
    private Double spentUsd = 0.0;    // money spent on this account in USD

    @Enumerated(jakarta.persistence.EnumType.STRING)
    private AccountStatus status = AccountStatus.ACTIVE;


}
