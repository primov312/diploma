package com.rocketcredit.backend.signals;

import java.time.Instant;

/** Response bodies of the social connection endpoints. */
public final class SocialConnectionDtos {
    private SocialConnectionDtos() {}
    /** Connection state. */
    public record Status(boolean configured, boolean connected, String provider, String displayName,
                         Instant connectedAt, Instant expiresAt) {}
    /** URL to send the browser to. */
    public record StartResponse(String authorizeUrl) {}
}
