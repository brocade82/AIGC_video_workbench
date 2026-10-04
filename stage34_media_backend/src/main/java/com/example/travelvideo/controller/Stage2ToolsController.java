package com.example.travelvideo.controller;

import com.example.travelvideo.service.Stage2ToolsService;
import com.example.travelvideo.service.SafetyService;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import java.io.IOException;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/workbench/text-engine")
public class Stage2ToolsController {
    private final Stage2ToolsService tools;
    private final SafetyService safety;
    public Stage2ToolsController(Stage2ToolsService tools, SafetyService safety) { this.tools = tools; this.safety = safety; }
    @GetMapping("/materials") public Map<?, ?> materials() { return tools.materials(); }
    @GetMapping("/options") public Map<?, ?> options() { return tools.options(); }
    @GetMapping("/health") public Map<?, ?> health() { return tools.health(); }
    @PostMapping("/materials") public Map<?, ?> upload(@RequestParam("files") List<MultipartFile> files) throws IOException { return tools.upload(files); }
    @DeleteMapping("/materials/{kind}/{filename}") public Map<?, ?> delete(@PathVariable String kind, @PathVariable String filename) { return tools.deleteMaterial(kind, filename); }
    @PostMapping("/search") public Map<?, ?> search(@RequestBody Map<String, Object> body) {
        safety.requireSafe("检索词", String.valueOf(body.getOrDefault("query", "")), false);
        return tools.search(body);
    }
}
