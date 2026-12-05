package com.kotomate.app.ui;

import com.kotomate.app.AppContext;
import com.kotomate.core.config.ProfileConfig.Profile;
import javafx.scene.Node;

import java.util.function.Consumer;

/**
 * One sidebar page bound to the persisted {@link Profile}. {@link #refresh} copies the profile into the controls;
 * control edits build an updated profile and hand it to the shared sink. Edits made while refreshing are ignored.
 */
public abstract class ProfileView {
    protected final AppContext ctx;
    private final Consumer<Profile> sink;
    private boolean refreshing;

    protected ProfileView(AppContext ctx, Consumer<Profile> sink) {
        this.ctx = ctx;
        this.sink = sink;
    }

    /** The page's root node (usually a scroll pane). */
    public abstract Node node();

    /** Copies {@code p} into the controls. */
    protected abstract void show(Profile p);

    public final void refresh(Profile p) {
        refreshing = true;
        try {
            show(p);
        } finally {
            refreshing = false;
        }
    }

    protected final boolean refreshing() {
        return refreshing;
    }

    /** Saves {@code updated} unless the change came from {@link #refresh}. */
    protected final void push(Profile updated) {
        if (!refreshing) sink.accept(updated);
    }
}
