/*
 * Copyright 2019 Jeremy Jamet / Kunzisoft.
 *
 * This file is part of KeePassDX.
 *
 *  KeePassDX is free software: you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation, either version 3 of the License, or
 *  (at your option) any later version.
 *
 *  KeePassDX is distributed in the hope that it will be useful,
 *  but WITHOUT ANY WARRANTY; without even the implied warranty of
 *  MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *  GNU General Public License for more details.
 *
 *  You should have received a copy of the GNU General Public License
 *  along with KeePassDX.  If not, see <http://www.gnu.org/licenses/>.
 *
 */
package io.hecate.auth.database.element.node

import io.hecate.auth.database.element.EntryId
import io.hecate.auth.database.element.GroupId

/**
 * Nodes class to easily manage actions
 */
data class Nodes(
    val listEntriesIds: List<EntryId> = listOf(),
    val listGroupsIds: List<GroupId> = listOf()
) {
    fun isEmpty(): Boolean {
        return listEntriesIds.isEmpty() && listGroupsIds.isEmpty()
    }
}