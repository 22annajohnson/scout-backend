package com.scout.backend.infrastructure.swipe;

import com.scout.backend.domain.swipe.SwipeFailure;

/** Called only after the repository has authorized the candidate/photo pair under actor RLS. */
@FunctionalInterface
public interface SwipePhotoObjects {
    byte[] read(String key, String sha256, int bytes);
    static SwipePhotoObjects unavailable() {
        return (key, hash, bytes) -> { throw new SwipeFailure("storage_unavailable"); };
    }
}
