package com.example.fta.web;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ModelAttribute;

@ControllerAdvice
public class GlobalModel {

    @ModelAttribute("active")
    public String active(HttpServletRequest req) {
        String uri = req.getRequestURI();
        if (uri == null) return "";
        if (uri.startsWith("/account")) return "account";
        // home/analyzer
        if (uri.startsWith("/analyser")) return "analyser";
        if (uri.equals("/")) return "index";
        return "";
    }
}
