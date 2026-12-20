/*
 * SPDX-License-Identifier: AGPL-3.0-or-later
 * Copyright (C) 2026 Rafayel Gardishyan
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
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
