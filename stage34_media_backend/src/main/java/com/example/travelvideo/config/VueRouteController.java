package com.example.travelvideo.config;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

/**
 * Vue Router history 模式回退：Java 直接打开 /tasks、/storyboard 等子路由时返回 index。
 */
@Controller
public class VueRouteController {

    @GetMapping(value = {
            "/generate",
            "/text-tools",
            "/images",
            "/tasks",
            "/assets",
            "/videos",
            "/system",
            "/compliance",
            "/storyboard",
            "/storyboard/{id:[0-9]+}"
    })
    public String forwardToIndex() {
        return "forward:/index.html";
    }
}
