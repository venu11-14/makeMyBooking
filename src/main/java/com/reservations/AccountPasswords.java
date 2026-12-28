package com.reservations;

import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

final class AccountPasswords {
    private static final Pattern LETTER = Pattern.compile("[A-Za-z]");
    private static final Pattern DIGIT = Pattern.compile("[0-9]");
    private static final Pattern SPECIAL = Pattern.compile("\\p{Punct}");

    private AccountPasswords() {}

    static void validate(String password, String confirmation) {
        if (password == null || password.length() < 8 || password.length() > 20
                || !LETTER.matcher(password).find() || !DIGIT.matcher(password).find()
                || !SPECIAL.matcher(password).find()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                "Use 8–20 characters with at least one letter, one digit, and one special character.");
        }
        if (!password.equals(confirmation)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The passwords do not match.");
        }
    }
}
