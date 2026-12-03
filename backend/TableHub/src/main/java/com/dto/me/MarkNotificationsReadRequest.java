package com.dto.me;

import java.util.List;

public record MarkNotificationsReadRequest(List<Long> ids, boolean all) {

    public boolean hasTarget() {
        return all || (ids != null && !ids.isEmpty());
    }
}
