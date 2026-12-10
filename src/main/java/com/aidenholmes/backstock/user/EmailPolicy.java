package com.aidenholmes.backstock.user;

import java.util.Locale;

public final class EmailPolicy {

    public static final int MAX_LENGTH = 254;

    private EmailPolicy() {}

    public static String normalize(String email) {
        return email.strip().toLowerCase(Locale.ROOT);
    }
}
