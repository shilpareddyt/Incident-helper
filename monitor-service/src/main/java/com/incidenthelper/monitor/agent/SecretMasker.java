package com.incidenthelper.monitor.agent;

import java.util.regex.Pattern;

/** Masks passwords and keys in everything sent to the model. It recognizes common forms, not every possible secret. */
final class SecretMasker {

    private static final String MASK = "[MASKED]";
    private static final String NAME = "[\\w.-]*(?i:password|passwd|pwd|secret|api[-_]?key|access[-_]?key|private[-_]?key|credential|token)[\\w.-]*";

    /** ${DB_PASSWORD:default} keeps the variable name, which matters for diagnosis. */
    private static final Pattern PLACEHOLDER = Pattern.compile("(\\$\\{" + NAME + ":)[^}]+(})");
    private static final Pattern QUOTED = Pattern.compile("(" + NAME + "[\"']?\\s*[:=]\\s*)([\"'])(?!\\$\\{)[^\"'\\n]+\\2");
    private static final Pattern UNQUOTED = Pattern.compile("(" + NAME + "\\s*[:=][ \\t]*)(?![\"']|\\$\\{|\\[MASKED)[^\\s,;}\\]]+");
    private static final Pattern XML = Pattern.compile("(<(" + NAME + ")>)[^<$\\n]+(</)");
    private static final Pattern CONNECT_STRING = Pattern.compile("(\\w+/)[^\\s/@]+(@)");
    private static final Pattern URL_LOGIN = Pattern.compile("(://[^\\s:/@]+:)[^\\s/@]+(@)");
    private static final Pattern SQL = Pattern.compile("(?i)(identified\\s+by\\s+)\\S+");
    private static final Pattern KEY = Pattern.compile("(?:sk-|xai-|gsk_)[A-Za-z0-9_-]{16,}|(?<=(?i:bearer|basic) )[A-Za-z0-9._~+/=-]{8,}");

    private SecretMasker() {
    }

    /** For logs, configuration and documentation. */
    static String mask(String text) {
        return UNQUOTED.matcher(maskSource(text)).replaceAll("$1" + MASK);
    }

    /** For source code, where an unquoted "password = x" is a variable, not a secret. */
    static String maskSource(String text) {
        String s = PLACEHOLDER.matcher(text).replaceAll("$1" + MASK + "$2");
        s = QUOTED.matcher(s).replaceAll("$1$2" + MASK + "$2");
        s = XML.matcher(s).replaceAll("$1" + MASK + "$3");
        s = CONNECT_STRING.matcher(s).replaceAll("$1" + MASK + "$2");
        s = URL_LOGIN.matcher(s).replaceAll("$1" + MASK + "$2");
        s = SQL.matcher(s).replaceAll("$1" + MASK);
        return KEY.matcher(s).replaceAll(MASK);
    }
}
