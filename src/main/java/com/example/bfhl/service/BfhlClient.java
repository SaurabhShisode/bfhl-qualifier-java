package com.example.bfhl.service;

import com.example.bfhl.config.BfhlProps;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.*;
import org.springframework.stereotype.Component;
import org.springframework.util.StreamUtils;
import org.springframework.web.client.RestTemplate;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Component
public class BfhlClient {

    private final BfhlProps props;
    private final RestTemplate http;
    private final ObjectMapper mapper = new ObjectMapper();

    public BfhlClient(BfhlProps props) {
        this.props = props;
        this.http = new RestTemplate();
    }

    public void run() {
        try {
            // 1) Generate webhook
            String generateUrl = props.getGenerateUrl();
            Map<String, Object> body = new HashMap<>();
            body.put("name", props.getName());
            body.put("regNo", props.getRegNo());
            body.put("email", props.getEmail());

            ResponseEntity<String> genResp = http.exchange(
                    generateUrl, HttpMethod.POST, json(body), String.class);

            if (!genResp.getStatusCode().is2xxSuccessful() || genResp.getBody() == null) {
                System.err.println("Generate webhook failed: " + genResp.getStatusCode() + " " + genResp.getBody());
                return;
            }

            JsonNode genJson = mapper.readTree(genResp.getBody());
            String webhookUrl = getText(genJson, "webhook", "webhookUrl");
            String accessToken = getText(genJson, "accessToken", "token");

            if (webhookUrl == null || webhookUrl.isBlank()) {
                webhookUrl = props.getSubmitFallbackUrl(); // fallback per PDF
            }
            if (accessToken == null || accessToken.isBlank()) {
                System.err.println("No accessToken returned; cannot submit.");
                return;
            }

            // 2) Choose which SQL file to use (Odd/Even by last two digits of regNo)
            String sql = resolveSql(props.getRegNo());

            // 3) Persist selected SQL locally (project build folder)
            File out = new File("build/bfhl-final-query.sql");
            out.getParentFile().mkdirs();
            try (FileOutputStream fos = new FileOutputStream(out)) {
                fos.write(sql.getBytes(StandardCharsets.UTF_8));
            }
            System.out.println("Saved final SQL to: " + out.getAbsolutePath());

            // 4) Submit finalQuery to webhook with JWT
            Map<String, Object> submit = new HashMap<>();
            submit.put("finalQuery", sql);

            HttpHeaders h = new HttpHeaders();
            h.setContentType(MediaType.APPLICATION_JSON);
            h.set("Authorization", accessToken);

            ResponseEntity<String> subResp = http.exchange(
                    webhookUrl, HttpMethod.POST, new HttpEntity<>(mapper.writeValueAsString(submit), h), String.class);

            System.out.println("Submission status: " + subResp.getStatusCode());
            System.out.println("Submission body: " + subResp.getBody());

        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    private HttpEntity<String> json(Object o) throws Exception {
        HttpHeaders h = new HttpHeaders();
        h.setContentType(MediaType.APPLICATION_JSON);
        return new HttpEntity<>(mapper.writeValueAsString(o), h);
    }

    private static String getText(JsonNode node, String... keys) {
        for (String k : keys) {
            JsonNode v = node.get(k);
            if (v != null && !v.isNull() && !v.asText("").isBlank()) return v.asText();
        }
        return null;
    }

    private String resolveSql(String regNo) throws Exception {
        // Allow override via env var (handy while testing)
        String override = System.getenv("FINAL_SQL");
        if (override != null && !override.isBlank()) return override.trim();

        int lastTwo = extractLastTwoDigits(regNo);
        boolean isOdd = (lastTwo % 2) == 1;
        String resource =  "sql/question2.sql";

        ClassPathResource res = new ClassPathResource(resource);
        if (!res.exists()) throw new IllegalStateException("Missing SQL resource: " + resource);

        String sql = StreamUtils.copyToString(res.getInputStream(), StandardCharsets.UTF_8).trim();
        if (sql.isBlank()) throw new IllegalStateException(resource + " is empty. Paste your final SQL there.");
        return sql;
    }

    private int extractLastTwoDigits(String s) {
        // grab last two digits anywhere in string
        Matcher m = Pattern.compile("(\\d{2})(?!.*\\d)").matcher(s);
        if (m.find()) {
            return Integer.parseInt(m.group(1));
        }
        // if no 2 digits, fall back to last single digit or 0
        m = Pattern.compile("(\\d)(?!.*\\d)").matcher(s);
        return m.find() ? Integer.parseInt(m.group(1)) : 0;
    }
}
