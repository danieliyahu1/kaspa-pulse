package com.kaspapulse.nodes;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The kasnodes.com pages are Next.js apps; their data sits in streamed payload chunks.
 * This decodes those chunks and pulls individual JSON values out of the payload.
 */
public final class KasnodesPayload {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Pattern PUSH =
            Pattern.compile("self\\.__next_f\\.push\\(\\[1,\"([\\s\\S]*?)\"\\]\\)");

    private KasnodesPayload() {}

    public static String decode(String html) {
        Matcher matcher = PUSH.matcher(html);
        StringBuilder payload = new StringBuilder();
        while (matcher.find()) {
            String chunk = decodeChunk(matcher.group(1));
            if (chunk != null) payload.append(chunk);
        }
        return payload.toString();
    }

    /**
     * Returns the JSON array or object that follows {@code "key":} in the payload,
     * or {@code null} when the key or a value of the expected shape is absent.
     */
    public static String jsonValue(String payload, String key, char open) {
        String needle = "\"" + key + "\":";
        int keyIndex = payload.indexOf(needle);
        if (keyIndex < 0) return null;
        int start = keyIndex + needle.length();
        while (start < payload.length() && Character.isWhitespace(payload.charAt(start))) start++;
        if (start >= payload.length() || payload.charAt(start) != open) return null;
        int end = closing(payload, start, open, open == '[' ? ']' : '}');
        return payload.substring(start, end + 1);
    }

    private static String decodeChunk(String raw) {
        try {
            return JSON.readValue("\"" + raw + "\"", String.class);
        } catch (JsonProcessingException e) {
            return null;
        }
    }

    private static int closing(String payload, int start, char open, char close) {
        int depth = 0;
        for (int i = start; i < payload.length(); i++) {
            char c = payload.charAt(i);
            if (c == '"') {
                i = endOfString(payload, i);
            } else if (c == open) {
                depth++;
            } else if (c == close && --depth == 0) {
                return i;
            }
        }
        throw new IllegalArgumentException("unterminated " + open + " value in page payload");
    }

    private static int endOfString(String payload, int quoteIndex) {
        for (int i = quoteIndex + 1; i < payload.length(); i++) {
            char c = payload.charAt(i);
            if (c == '\\') i++;
            else if (c == '"') return i;
        }
        throw new IllegalArgumentException("unterminated string in page payload");
    }
}
