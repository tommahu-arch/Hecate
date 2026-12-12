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

import io.hecate.auth.database.element.CustomData
import io.hecate.auth.database.element.DateInstant
import io.hecate.auth.database.element.Tags
import java.util.UUID

interface NodeKDBXInterface : NodeTimeInterface {

    var usageCount: ULong
    var locationChanged: DateInstant
    var customData: CustomData
    var tags: Tags
    var previousParentGroup: UUID
}
