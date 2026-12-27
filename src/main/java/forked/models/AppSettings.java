/*
 * SPDX-License-Identifier: MIT
 * Copyright (c) 2026 Rafayel Gardishyan
 *
 * Licensed under the MIT License. See LICENSE in the project root for details.
 */

package forked.models;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Single-row application settings persisted in PostgreSQL.
 */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "app_settings")
public class AppSettings {

    public static final int SINGLETON_ID = 1;

    @Id
    private Integer id = SINGLETON_ID;

    @Column(name = "api_public_read", nullable = false)
    private boolean apiPublicRead;

    @Column(name = "mcp_enabled")
    private Boolean mcpEnabled = Boolean.FALSE;

    public AppSettings(boolean apiPublicRead) {
        this(apiPublicRead, false);
    }

    public AppSettings(boolean apiPublicRead, boolean mcpEnabled) {
        this.id = SINGLETON_ID;
        this.apiPublicRead = apiPublicRead;
        this.mcpEnabled = mcpEnabled;
    }

    public boolean isMcpEnabled() {
        return Boolean.TRUE.equals(mcpEnabled);
    }

    public void setMcpEnabled(boolean mcpEnabled) {
        this.mcpEnabled = mcpEnabled;
    }
}
