package com.docassist;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * DocAssist - Technical Documentation Platform
 *
 * Entry point for the Java-based online help system.
 * Provides REST APIs for document management, XSLT-based rendering,
 * and integration with the Python RAG service for AI-powered Q&A.
 */
@SpringBootApplication
public class DocAssistApplication {

    public static void main(String[] args) {
        SpringApplication.run(DocAssistApplication.class, args);
    }
}
