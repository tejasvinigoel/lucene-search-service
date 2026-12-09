package com.lucene.search;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableAsync;

@SpringBootApplication
@EnableAsync
public class LuceneSearchApplication {
    public static void main(String[] args) {
        SpringApplication.run(LuceneSearchApplication.class, args);
    }
}