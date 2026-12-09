package com.moderndigitalbanking.auth;

import java.util.UUID;

/** Carry persisted identity internally; never serialize credential hashes. */
public record User(UUID id, String name, String email, String passwordHash) {
    /** Avoid accidental credential disclosure in logs. */
    @Override public String toString() { return "User[id=" + id + "]"; }
}
