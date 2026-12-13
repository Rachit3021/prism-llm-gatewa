package com.prism.api.controller;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

/** Serves the static ops console (src/main/resources/static/console.html). */
@Controller
public class ConsoleController {

    @GetMapping({"/", "/console", "/dashboard"})
    public String console() {
        return "redirect:/console.html";
    }
}
