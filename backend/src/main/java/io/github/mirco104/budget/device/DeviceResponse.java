package io.github.mirco104.budget.device;

import java.time.Instant;

/** A device that stays signed in (US45); {@code current} is the device of this session. */
public record DeviceResponse(
        Long id, String label, Instant createdAt, Instant lastUsedAt, Instant expiresAt, boolean current) {

    static DeviceResponse from(DeviceToken device, boolean current) {
        return new DeviceResponse(device.getId(), device.getLabel(), device.getCreatedAt(), device.getLastUsedAt(),
                device.expiresAt(), current);
    }
}
