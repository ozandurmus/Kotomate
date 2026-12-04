package com.kotomate.core.action;

public record Action(String id, int priority, Runnable action) {

    public Action {
        if (id == null || id.isBlank()) throw new IllegalArgumentException("id must not be blank");
        if (action == null) throw new IllegalArgumentException("action must not be null");
    }
}
