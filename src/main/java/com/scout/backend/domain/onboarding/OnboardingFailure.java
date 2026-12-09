package com.scout.backend.domain.onboarding;

import java.util.Map;
public final class OnboardingFailure extends RuntimeException {
    private final String code;
    private final Map<String,String> fields;
    public OnboardingFailure(String code) { this(code, Map.of()); }
    public OnboardingFailure(String code, Map<String,String> fields) { super(code); this.code=code; this.fields=Map.copyOf(fields); }
    public String code() { return code; }
    public Map<String,String> fields() { return fields; }
}
