package com.nithingodugu.tomatolive.dto;

import org.springframework.web.server.ResponseStatusException;

import static org.springframework.http.HttpStatus.FORBIDDEN;

public record Actor(String id, String role) {
    public boolean admin() {
        return "admin".equals(role);
    }

    public void require(String expected) {
        if (!expected.equals(role)) throw new ResponseStatusException(FORBIDDEN, "Requires " + expected);
    }

    public void checkRider(String riderId) {
        require("rider");
        if (!id.equals(riderId)) throw new ResponseStatusException(FORBIDDEN, "Not your rider account");
    }
}
