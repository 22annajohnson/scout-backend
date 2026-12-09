package com.scout.backend.domain.swipe;

public final class SwipeFailure extends RuntimeException {
    public SwipeFailure(String code) { super(code); }
    public String code() { return getMessage(); }
}
