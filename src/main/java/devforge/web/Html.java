package devforge.web;

import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

public final class Html {

    private static final MediaType TEXT_HTML = MediaType.parseMediaType("text/html;charset=UTF-8");

    private Html() {
    }

    public static ResponseEntity<String> response(int status, String body) {
        return ResponseEntity.status(status).contentType(TEXT_HTML).body(body);
    }

    public static String page(String title, String body) {
        return "<!DOCTYPE html><html lang=\"pt-BR\"><head><meta charset=\"utf-8\"><title>" + title + "</title></head>"
                + "<body style=\"font-family:system-ui;max-width:640px;margin:3rem auto;padding:1rem\">"
                + body
                + "</body></html>";
    }
}
