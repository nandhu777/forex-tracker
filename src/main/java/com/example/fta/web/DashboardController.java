package com.example.fta.web;

import com.example.fta.core.FxLists;
import com.example.fta.core.RiskMath;
import com.example.fta.dto.TradeForm;
import com.example.fta.state.AccountState;
import com.example.fta.state.AccountStateRepository;
import com.example.fta.state.AccountStatus;
import com.example.fta.trade.*;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.stream.Collectors;

@Controller
public class DashboardController {
    private final AccountStateRepository stateRepo;
    private final TradeRepository tradeRepo;

    private static final DateTimeFormatter FORM_TS =
            java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm");

    public DashboardController(AccountStateRepository stateRepo, TradeRepository tradeRepo) {
        this.stateRepo = stateRepo; this.tradeRepo = tradeRepo;
    }

    // ---------- Helpers ----------
    private AccountState getState() {
        return stateRepo.findAll().stream().findFirst().orElseGet(() -> stateRepo.save(new AccountState()));
    }
    private double currentBalance(AccountState s) {
        double closedSum = tradeRepo.findAll().stream().filter(t -> t.getPnl()!=null).mapToDouble(Trade::getPnl).sum();
        return RiskMath.round2(s.getStartingBalance() + closedSum);
    }
    private static String monthKey(Instant instant) {
        ZonedDateTime z = instant.atZone(ZoneId.systemDefault());
        return z.getYear() + "-" + String.format("%02d", z.getMonthValue());
    }

    // ---------- Dashboard ----------
    @GetMapping("/")
    public String index(
            @RequestParam(defaultValue="ALL") String status,
            @RequestParam(defaultValue="ALL") String pair,
            @RequestParam(defaultValue="ALL") String month,
            @RequestParam(defaultValue="") String text,
            Model model) {

        AccountState s = getState();
        List<Trade> all = tradeRepo.findAll();

        // months list
        List<String> months = all.stream().map(t -> monthKey(t.getOpenedAt()))
                .filter(StringUtils::hasText).distinct().sorted(Comparator.reverseOrder()).toList();
        List<String> monthsFilter = new ArrayList<>();
        monthsFilter.add("ALL"); monthsFilter.addAll(months);

        // filter
        List<Trade> filtered = all.stream().filter(t -> {
            if (!"ALL".equals(status)) {
                if ("OPEN".equals(status) && t.getStatus()!=Status.OPEN) return false;
                if ("CLOSED".equals(status) && t.getStatus()==Status.OPEN) return false;
            }
            if (!"ALL".equals(pair) && !Objects.equals(pair, t.getPair())) return false;
            if (!"ALL".equals(month) && !Objects.equals(month, monthKey(t.getOpenedAt()))) return false;
            if (StringUtils.hasText(text)) {
                String q = text.toLowerCase();
                if (!((t.getPair()+" "+(t.getNote()==null?"":t.getNote())).toLowerCase().contains(q))) return false;
            }
            return true;
        }).sorted(Comparator.comparing(Trade::getOpenedAt).reversed()).toList();

        // stats
        List<Trade> closed = all.stream().filter(t -> t.getStatus()!=Status.OPEN).toList();
        long wins = closed.stream().filter(t -> (t.getPnl()!=null && t.getPnl() > 0)).count();
        double sumR = closed.stream().map(t->t.getRMultiple()==null?0.0:t.getRMultiple()).mapToDouble(Double::doubleValue).sum();
        double sumPnl = closed.stream().map(t->t.getPnl()==null?0.0:t.getPnl()).mapToDouble(Double::doubleValue).sum();
        double winrate = closed.isEmpty() ? 0 : (wins*100.0/closed.size());

        // monthly summary
        Map<String, List<Trade>> byMonth = all.stream().collect(Collectors.groupingBy(t -> monthKey(t.getOpenedAt())));
        List<Map<String,Object>> monthly = byMonth.entrySet().stream().sorted(Map.Entry.comparingByKey())
                .map(e -> {
                    List<Trade> ts = e.getValue();
                    Map<String,Object> m = new LinkedHashMap<>();
                    m.put("k", e.getKey());
                    m.put("trades", ts.size());
                    List<Trade> closedTs = ts.stream().filter(t -> t.getStatus()!=Status.OPEN).toList();
                    m.put("closed", closedTs.size());
                    long w = closedTs.stream().filter(t -> (t.getPnl()!=null && t.getPnl()>0)).count();
                    long l = closedTs.size() - w;
                    double r = closedTs.stream().map(t->t.getRMultiple()==null?0.0:t.getRMultiple()).mapToDouble(Double::doubleValue).sum();
                    double p = closedTs.stream().map(t->t.getPnl()==null?0.0:t.getPnl()).mapToDouble(Double::doubleValue).sum();
                    m.put("wins", w); m.put("losses", l); m.put("r", r); m.put("pnl", RiskMath.round2(p));
                    return m;
                }).toList();

        model.addAttribute("state", s);
        model.addAttribute("currentBalance", currentBalance(s));
        model.addAttribute("pairs", FxLists.PAIRS);
        model.addAttribute("currencies", FxLists.CURRENCIES);

        model.addAttribute("filterStatus", status);
        model.addAttribute("filterPair", pair);
        model.addAttribute("filterMonth", month);
        model.addAttribute("filterText", text);
        model.addAttribute("months", monthsFilter);

        model.addAttribute("trades", filtered);
        model.addAttribute("statsTotal", all.size());
        model.addAttribute("statsOpen", all.size()-closed.size());
        model.addAttribute("statsClosed", closed.size());
        model.addAttribute("statsWinrate", winrate);
        model.addAttribute("statsSumR", sumR);
        model.addAttribute("statsSumPnl", RiskMath.round2(sumPnl));
        model.addAttribute("monthly", monthly);

        return "index";
    }

    // ---------- Account state ----------
    @PostMapping("/state")
    public String updateState(@RequestParam String accountCurrency,
                              @RequestParam double startingBalance) {
        AccountState s = getState();
        s.setAccountCurrency(accountCurrency);
        s.setStartingBalance(startingBalance);
        stateRepo.save(s);
        return "redirect:/";
    }

    @PostMapping("/rollover")
    public String rollover() {
        AccountState s = getState();
        s.setStartingBalance(currentBalance(s));
        stateRepo.save(s);
        return "redirect:/analyser";
    }

    @PostMapping("/trades")
    public String createTrade(TradeForm f) {
        AccountState s = getState();
        double riskAmount = RiskMath.round2(currentBalance(s) * (f.riskPct / 100.0));

        Trade t = new Trade();
        t.setPair(f.pair);
        t.setSide(f.side);

        // ---- robust timestamp handling ----
        String ts = f.timestamp;
        LocalDateTime ldt = (ts == null || ts.isBlank())
                ? LocalDateTime.now()
                : LocalDateTime.parse(ts.replace(' ', 'T'), FORM_TS);

        t.setOpenedAt(ldt.atZone(ZoneId.systemDefault()).toInstant());
        // -----------------------------------

        t.setRiskPct(f.riskPct);
        t.setRiskAmount(riskAmount);
        t.setEntryPrice(f.entry);
        t.setStopPrice(f.stop);
        t.setTakeProfit(f.takeProfit);
        t.setUnits(f.units);
        t.setStatus(Status.OPEN);
        t.setArchived(false);
        t.setNote(f.note == null ? "" : f.note.trim());

        tradeRepo.save(t);
        return "redirect:/analyser";
    }
    @PostMapping("/trades/{id}/close")
    public String closeTrade(@PathVariable Long id, @RequestParam double exitPrice) {
        Trade t = tradeRepo.findById(id).orElseThrow();
        t.setExitPrice(exitPrice);
        double r = RiskMath.computeR(t.getSide(), t.getEntryPrice(), t.getStopPrice(), exitPrice);
        t.setRMultiple(r);
        t.setPnl(RiskMath.round2(t.getRiskAmount() * r));
        t.setClosedAt(Instant.now());
        t.setStatus(t.getPnl() >= 0 ? Status.WIN : Status.LOSS);
        tradeRepo.save(t);
        return "redirect:/analyser";
    }

    @PostMapping("/trades/{id}/breakeven")
    public String breakeven(@PathVariable Long id) {
        Trade t = tradeRepo.findById(id).orElseThrow();
        t.setExitPrice(t.getEntryPrice());
        t.setRMultiple(0.0);
        t.setPnl(0.0);
        t.setClosedAt(Instant.now());
        t.setStatus(Status.BE);
        tradeRepo.save(t);
        return "redirect:/analyser";
    }

    @PostMapping("/trades/{id}/delete")
    public String delete(@PathVariable Long id) {
        tradeRepo.deleteById(id);
        return "redirect:/analyser";
    }

    @PostMapping("/archiveMonth")
    public String archiveMonth(@RequestParam String month) {
        if (!StringUtils.hasText(month) || "ALL".equals(month)) return "redirect:/";
        List<Trade> all = tradeRepo.findAll();
        for (Trade t : all) {
            if (month.equals(monthKey(t.getOpenedAt()))) {
                t.setArchived(true);
            }
        }
        tradeRepo.saveAll(all);
        return "redirect:/analyser?month="+month;
    }

    // ---------- Export / Import ----------
    @GetMapping(value="/export/csv", produces="text/csv")
    @ResponseBody
    public String exportCsv() {
        String[] headers = { "id","openedAt","closedAt","pair","side","status","riskPct","riskAmount","entryPrice","stopPrice","takeProfit","exitPrice","rMultiple","pnl","note","units" };
        List<Trade> all = tradeRepo.findAll();
        StringBuilder sb = new StringBuilder();
        sb.append(String.join(",", headers)).append("\n");
        for (Trade t : all) {
            List<String> cols = new ArrayList<>();
            cols.add(String.valueOf(t.getId()));
            cols.add(t.getOpenedAt()==null?"":t.getOpenedAt().toString());
            cols.add(t.getClosedAt()==null?"":t.getClosedAt().toString());
            cols.add(n(t.getPair())); cols.add(n(t.getSide())); cols.add(n(t.getStatus()));
            cols.add(String.valueOf(t.getRiskPct())); cols.add(String.valueOf(t.getRiskAmount()));
            cols.add(String.valueOf(t.getEntryPrice())); cols.add(String.valueOf(t.getStopPrice()));
            cols.add(n(t.getTakeProfit())); cols.add(n(t.getExitPrice()));
            cols.add(n(t.getRMultiple())); cols.add(n(t.getPnl()));
            cols.add(escapeCsv(t.getNote())); cols.add(n(t.getUnits()));
            sb.append(String.join(",", cols)).append("\n");
        }
        return sb.toString();
    }
    private static String n(Object o){ return o==null? "": String.valueOf(o); }
    private static String escapeCsv(String s){
        if (s==null) return "";
        if (s.contains(",") || s.contains("\"")) return "\""+ s.replace("\"","\"\"")+"\"";
        return s;
    }

    @GetMapping(value="/export/json", produces="application/json")
    @ResponseBody
    public Map<String,Object> exportJson() {
        AccountState s = getState();
        Map<String,Object> map = new LinkedHashMap<>();
        map.put("accountCurrency", s.getAccountCurrency());
        map.put("startingBalance", s.getStartingBalance());
        map.put("trades", tradeRepo.findAll());
        return map;
    }
    @GetMapping("/account")
    public String account(Model model) {
        AccountState s = getState();
        model.addAttribute("state", s);
        model.addAttribute("currencies", FxLists.CURRENCIES);
        model.addAttribute("statuses", AccountStatus.values());
        return "account";
    }

    @PostMapping("/account")
    public String saveAccount(@RequestParam String accountCurrency,
                              @RequestParam double startingBalance,
                              @RequestParam(required=false) String provider,
                              @RequestParam(required=false, defaultValue="0") Double spentUsd,
                              @RequestParam AccountStatus status) {
        AccountState s = getState();
        s.setAccountCurrency(accountCurrency);
        s.setStartingBalance(startingBalance);
        s.setProvider(provider == null ? "" : provider.trim());
        s.setSpentUsd(spentUsd == null ? 0.0 : spentUsd);
        s.setStatus(status);
        stateRepo.save(s);
        return "redirect:/account?saved=1";
    }
    // ---------- Analyzer (separate page) ----------
    @GetMapping("/analyser")
    public String analyser(
            @RequestParam(defaultValue="ALL") String status,
            @RequestParam(defaultValue="ALL") String pair,
            @RequestParam(defaultValue="ALL") String month,
            @RequestParam(defaultValue="") String text,
            Model model) {

        AccountState s = getState();
        List<Trade> all = tradeRepo.findAll();

        // months list
        List<String> months = all.stream()
                .map(t -> monthKey(t.getOpenedAt()))
                .filter(org.springframework.util.StringUtils::hasText)
                .distinct()
                .sorted(Comparator.reverseOrder())
                .toList();
        List<String> monthsFilter = new ArrayList<>();
        monthsFilter.add("ALL"); monthsFilter.addAll(months);

        // filter
        List<Trade> filtered = all.stream().filter(t -> {
            if (!"ALL".equals(status)) {
                if ("OPEN".equals(status) && t.getStatus()!=Status.OPEN) return false;
                if ("CLOSED".equals(status) && t.getStatus()==Status.OPEN) return false;
            }
            if (!"ALL".equals(pair) && !Objects.equals(pair, t.getPair())) return false;
            if (!"ALL".equals(month) && !Objects.equals(month, monthKey(t.getOpenedAt()))) return false;
            if (org.springframework.util.StringUtils.hasText(text)) {
                String q = text.toLowerCase();
                if (!((t.getPair()+" "+(t.getNote()==null?"":t.getNote())).toLowerCase().contains(q))) return false;
            }
            return true;
        }).sorted(Comparator.comparing(Trade::getOpenedAt).reversed()).toList();

        // stats
        List<Trade> closed = all.stream().filter(t -> t.getStatus()!=Status.OPEN).toList();
        long wins = closed.stream().filter(t -> (t.getPnl()!=null && t.getPnl() > 0)).count();
        double sumR = closed.stream().map(t->t.getRMultiple()==null?0.0:t.getRMultiple()).mapToDouble(Double::doubleValue).sum();
        double sumPnl = closed.stream().map(t->t.getPnl()==null?0.0:t.getPnl()).mapToDouble(Double::doubleValue).sum();
        double winrate = closed.isEmpty() ? 0 : (wins*100.0/closed.size());

        // monthly summary
        Map<String, List<Trade>> byMonth = all.stream()
                .collect(Collectors.groupingBy(t -> monthKey(t.getOpenedAt())));
        List<Map<String,Object>> monthly = byMonth.entrySet().stream()
                .sorted(Map.Entry.comparingByKey())
                .map(e -> {
                    List<Trade> ts = e.getValue();
                    Map<String,Object> m = new LinkedHashMap<>();
                    m.put("k", e.getKey());
                    m.put("trades", ts.size());
                    List<Trade> closedTs = ts.stream().filter(t -> t.getStatus()!=Status.OPEN).toList();
                    m.put("closed", closedTs.size());
                    long w = closedTs.stream().filter(t -> (t.getPnl()!=null && t.getPnl()> 0)).count();
                    long l = closedTs.size() - w;
                    double r = closedTs.stream().map(t->t.getRMultiple()==null?0.0:t.getRMultiple()).mapToDouble(Double::doubleValue).sum();
                    double p = closedTs.stream().map(t->t.getPnl()==null?0.0:t.getPnl()).mapToDouble(Double::doubleValue).sum();
                    m.put("wins", w); m.put("losses", l); m.put("r", r); m.put("pnl", RiskMath.round2(p));
                    return m;
                }).toList();

        model.addAttribute("state", s);
        model.addAttribute("currentBalance", currentBalance(s));
        model.addAttribute("pairs", FxLists.PAIRS);
        model.addAttribute("currencies", FxLists.CURRENCIES);

        model.addAttribute("filterStatus", status);
        model.addAttribute("filterPair", pair);
        model.addAttribute("filterMonth", month);
        model.addAttribute("filterText", text);
        model.addAttribute("months", monthsFilter);

        model.addAttribute("trades", filtered);
        model.addAttribute("statsTotal", all.size());
        model.addAttribute("statsOpen", all.size()-closed.size());
        model.addAttribute("statsClosed", closed.size());
        model.addAttribute("statsWinrate", winrate);
        model.addAttribute("statsSumR", sumR);
        model.addAttribute("statsSumPnl", RiskMath.round2(sumPnl));
        model.addAttribute("monthly", monthly);

        return "analyser"; // templates/analyser.html
    }


    @PostMapping("/import/json")
    public String importJson(@RequestParam("file") MultipartFile file,
                             @RequestParam(defaultValue="replace") String mode) throws IOException {
        String json = file.getInputStream().readAllBytes().length == 0 ? "" :
                new String(file.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        if (!StringUtils.hasText(json)) return "redirect:/";
        // Minimal tolerant import
        // Expect { accountCurrency, startingBalance, trades: [ {...same fields as entity...} ] }
        // For brevity: replace everything if mode=replace, else append.
        try (var reader = new java.io.StringReader(json)) {
            var obj = new com.fasterxml.jackson.databind.ObjectMapper().readValue(reader, Map.class);
            if ("replace".equals(mode)) tradeRepo.deleteAll();

            Object ac = obj.get("accountCurrency");
            Object sb = obj.get("startingBalance");
            if (ac!=null || sb!=null) {
                AccountState s = getState();
                if (ac!=null) s.setAccountCurrency(String.valueOf(ac));
                if (sb!=null) s.setStartingBalance(Double.parseDouble(String.valueOf(sb)));
                stateRepo.save(s);
            }

            List<Map<String,Object>> list = (List<Map<String,Object>>) obj.get("trades");
            if (list!=null) {
                List<Trade> ts = new ArrayList<>();
                for (Map<String,Object> m : list) {
                    Trade t = new Trade();
                    t.setPair((String)m.get("pair"));
                    t.setSide(m.get("side")==null? Side.LONG : Side.valueOf(String.valueOf(m.get("side"))));
                    t.setOpenedAt(parseInstant(m.get("openedAt")));
                    t.setClosedAt(parseInstant(m.get("closedAt")));
                    t.setRiskPct(getD(m.get("riskPct"))); t.setRiskAmount(getD(m.get("riskAmount")));
                    t.setEntryPrice(getD(m.get("entryPrice"))); t.setStopPrice(getD(m.get("stopPrice")));
                    t.setTakeProfit(getDObj(m.get("takeProfit"))); t.setExitPrice(getDObj(m.get("exitPrice")));
                    t.setRMultiple(getDObj(m.get("rMultiple"))); t.setPnl(getDObj(m.get("pnl")));
                    t.setStatus(m.get("status")==null? Status.OPEN : Status.valueOf(String.valueOf(m.get("status"))));
                    t.setArchived(Boolean.parseBoolean(String.valueOf(m.getOrDefault("archived", "false"))));
                    t.setNote((String)m.getOrDefault("note",""));
                    t.setUnits(getDObj(m.get("units")));
                    ts.add(t);
                }
                tradeRepo.saveAll(ts);
            }
        } catch (Exception ignore) {}
        return "redirect:/analyser";
    }
    private static Instant parseInstant(Object o){
        if (o==null) return null;
        try { return Instant.parse(String.valueOf(o)); } catch(Exception e){ return null; }
    }
    private static Double getDObj(Object o){ return o==null? null : Double.parseDouble(String.valueOf(o)); }
    private static double getD(Object o){ return o==null? 0.0 : Double.parseDouble(String.valueOf(o)); }
}
