package com.example.fta.core;
import java.util.List;

public final class FxLists {
    private FxLists() {}
    public static final List<String> CURRENCIES = List.of("USD","EUR","INR","PHP","AUD","GBP","JPY");
    public static final List<String> PAIRS = List.of(
            "EURUSD","GBPUSD","USDJPY","USDCHF","USDCAD","AUDUSD","NZDUSD",
            "EURJPY","EURGBP","GBPJPY","XAUUSD","XAGUSD","BTCUSD","ETHUSD"
    );
}
