package com.klevar.claims.common.storage;

public enum StorageCategory {
    EVIDENCE("evidence"),
    EXPORTS("exports");

    private final String pathSegment;

    StorageCategory(String pathSegment) {
        this.pathSegment = pathSegment;
    }

    public String pathSegment() {
        return pathSegment;
    }
}
