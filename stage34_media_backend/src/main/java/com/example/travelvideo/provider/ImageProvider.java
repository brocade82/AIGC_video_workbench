package com.example.travelvideo.provider;

public interface ImageProvider {

    String generate(
            String prompt,
            String outputPath
    ) throws Exception;
}