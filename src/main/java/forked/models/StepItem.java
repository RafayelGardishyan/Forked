/*
 * SPDX-License-Identifier: MIT
 * Copyright (c) 2026 Rafayel Gardishyan
 *
 * Licensed under the MIT License. See LICENSE in the project root for details.
 */

package forked.models;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import lombok.EqualsAndHashCode;
import lombok.Getter;

@Getter
@EqualsAndHashCode
@Embeddable
public class StepItem {

    @Column(name = "section_header", nullable = false)
    private boolean sectionHeader;

    @Column(name = "unnumbered")
    private Boolean unnumbered = Boolean.FALSE;

    @Column(name = "text", nullable = false, length = 1000)
    private String text;

    protected StepItem() {} // required by Hibernate

    private StepItem(boolean sectionHeader, boolean unnumbered, String text) {
        this.sectionHeader = sectionHeader;
        this.unnumbered = unnumbered;
        this.text = text;
    }

    public boolean isUnnumbered() {
        return Boolean.TRUE.equals(unnumbered);
    }

    public static StepItem step(String instruction) {
        return new StepItem(false, false, instruction);
    }

    public static StepItem paragraph(String text) {
        return new StepItem(false, true, text);
    }

    public static StepItem section(String title) {
        return new StepItem(true, false, title);
    }
}
