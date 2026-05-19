package com.klevar.claims.ui;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

@Controller
public class UiShellController {

    @GetMapping("/register")
    public String register() {
        return "register";
    }
}
