/*
 * Copyright 2022 Jeremy Jamet / Kunzisoft.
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
package io.hecate.auth.database.merge

import io.hecate.auth.database.element.Attachment
import io.hecate.auth.database.element.CustomData
import io.hecate.auth.database.element.DateInstant
import io.hecate.auth.database.element.DeletedObject
import io.hecate.auth.database.element.EntryId
import io.hecate.auth.database.element.database.DatabaseKDB
import io.hecate.auth.database.element.database.DatabaseKDBX
import io.hecate.auth.database.element.entry.EntryKDB
import io.hecate.auth.database.element.entry.EntryKDBX
import io.hecate.auth.database.element.group.GroupKDB
import io.hecate.auth.database.element.group.GroupKDBX
import io.hecate.auth.database.element.node.NodeHandler
import io.hecate.auth.database.element.node.NodeId
import io.hecate.auth.database.element.node.NodeIdInt
import io.hecate.auth.database.element.node.NodeIdUUID
import io.hecate.auth.database.element.node.NodeVersioned
import io.hecate.auth.utils.readAllBytes
import java.io.IOException
import java.util.UUID

class DatabaseKDBXMerger(private var database: DatabaseKDBX) {

    var isRAMSufficient: (memoryWanted: ULong) -> Boolean = { true }

    /**
     * Merge a KDB database in a KDBX database, by default all data are copied from the KDB
     */
    fun merge(databaseToMerge: DatabaseKDB) {
        val rootGroup = database.rootGroup
        val rootGroupId = rootGroup?.nodeId
        val rootGroupToMerge = databaseToMerge.rootGroup
        val rootGroupIdToMerge = rootGroupToMerge?.nodeId

        if (rootGroupId == null || rootGroupIdToMerge == null) {
            throw IOException("Database is not open")
        }

        // Replace the UUID of the KDB root group to init seed
        databaseToMerge.removeGroupIndex(rootGroupToMerge)
        rootGroupToMerge.nodeId = NodeIdInt(0)
        databaseToMerge.addGroupIndex(rootGroupToMerge)

        // Merge children
        rootGroupToMerge.doForEachChild(
            object : NodeHandler<EntryKDB>() {
                override fun operate(node: EntryKDB): Boolean {
                    mergeEntry(rootGroup.nodeId, node, databaseToMerge)
                    return true
                }
            },
            object : NodeHandler<GroupKDB>() {
                override fun operate(node: GroupKDB): Boolean {
                    mergeGroup(rootGroup.nodeId, node, databaseToMerge)
                    return true
                }
            }
        )
    }

    /**
     * Utility method to transform KDB id nodes in KDBX id nodes
     */
    private fun getNodeIdUUIDFrom(seed: EntryId, intId: NodeId<Int>): EntryId {
        val seedUUID = seed.id
        val idInt = intId.id
        return NodeIdUUID(UUID(seedUUID.mostSignificantBits, seedUUID.leastSignificantBits + idInt))
    }

    /**
     * Utility method to merge a KDB entry
     */
    private fun mergeEntry(seed: EntryId, nodeToMerge: EntryKDB, databaseToMerge: DatabaseKDB) {
        val entryId: EntryId = nodeToMerge.nodeId
        val entry = database.getEntryById(entryId)

        databaseToMerge.getEntryById(entryId)?.let { srcEntryToMerge ->
            // Do not merge meta stream elements
            if (!srcEntryToMerge.isMetaStream()) {
                // Retrieve parent in current database
                var parentEntryToMerge: GroupKDBX? = null
                srcEntryToMerge.parent?.nodeId?.let {
                    val parentGroupIdToMerge = getNodeIdUUIDFrom(seed, it)
                    parentEntryToMerge = database.getGroupById(parentGroupIdToMerge)
                }
                // Copy attachment
                var newAttachment: Attachment? = null
                srcEntryToMerge.getAttachment(databaseToMerge.attachmentPool)?.let { attachment ->
                    val binarySize = attachment.binaryData.getSize()
                    val binaryData = database.buildNewBinaryAttachment(
                        isRAMSufficient.invoke(binarySize.toULong()),
                        attachment.binaryData.isCompressed,
                        attachment.binaryData.isProtected
                    )
                    attachment.binaryData.getInputDataStream(databaseToMerge.binaryCache)
                        .use { inputStream ->
                            binaryData.getOutputDataStream(database.binaryCache)
                                .use { outputStream ->
                                    inputStream.readAllBytes { buffer ->
                                        outputStream.write(buffer)
                                    }
                                }
                        }
                    newAttachment = Attachment(attachment.name, binaryData)
                }
                // Create new entry format
                val entryToMerge = EntryKDBX().apply {
                    this.nodeId = srcEntryToMerge.nodeId
                    this.icon = srcEntryToMerge.icon
                    this.creationTime = DateInstant(srcEntryToMerge.creationTime)
                    this.lastModificationTime = DateInstant(srcEntryToMerge.lastModificationTime)
                    this.lastAccessTime = DateInstant(srcEntryToMerge.lastAccessTime)
                    this.expiryTime = DateInstant(srcEntryToMerge.expiryTime)
                    this.expires = srcEntryToMerge.expires
                    this.title = srcEntryToMerge.title
                    this.username = srcEntryToMerge.username
                    this.password = srcEntryToMerge.password
                    this.url = srcEntryToMerge.url
                    this.notes = srcEntryToMerge.notes
                    newAttachment?.let {
                        this.putAttachment(it, database.attachmentPool)
                    }
                }
                if (entry != null) {
                    entry.updateWith(entryToMerge, false)
                } else if (parentEntryToMerge != null) {
                    database.addEntryTo(entryToMerge, parentEntryToMerge)
                }
            }
        }
    }

    /**
     * Utility method to merge a KDB group
     */
    private fun mergeGroup(seed: EntryId, nodeToMerge: GroupKDB, databaseToMerge: DatabaseKDB) {
        val groupId: NodeId<Int> = nodeToMerge.nodeId
        val group = database.getGroupById(getNodeIdUUIDFrom(seed, groupId))

        databaseToMerge.getGroupById(groupId)?.let { srcGroupToMerge ->
            // Retrieve parent in current database
            var parentGroupToMerge: GroupKDBX? = null
            srcGroupToMerge.parent?.nodeId?.let {
                val parentGroupIdToMerge = getNodeIdUUIDFrom(seed, it)
                parentGroupToMerge = database.getGroupById(parentGroupIdToMerge)
            }
            val groupToMerge = GroupKDBX().apply {
                this.nodeId = getNodeIdUUIDFrom(seed, srcGroupToMerge.nodeId)
                this.icon = srcGroupToMerge.icon
                this.creationTime = DateInstant(srcGroupToMerge.creationTime)
                this.lastModificationTime = DateInstant(srcGroupToMerge.lastModificationTime)
                this.lastAccessTime = DateInstant(srcGroupToMerge.lastAccessTime)
                this.expiryTime = DateInstant(srcGroupToMerge.expiryTime)
                this.expires = srcGroupToMerge.expires
                this.title = srcGroupToMerge.title
            }
            if (group != null) {
                group.updateWith(groupToMerge, false)
            } else if (parentGroupToMerge != null) {
                database.addGroupTo(groupToMerge, parentGroupToMerge)
            }
        }
    }

    /**
     * Merge a KDBX database in a KDBX database,
     * Try to take into account the modification date of each element
     * To make a merge as accurate as possible
     */
    fun merge(databaseToMerge: DatabaseKDBX) {

        // Merge settings
        if (database.nameChanged.isBefore(databaseToMerge.nameChanged)) {
            database.name = databaseToMerge.name
            database.nameChanged = databaseToMerge.nameChanged
        }
        if (database.descriptionChanged.isBefore(databaseToMerge.descriptionChanged)) {
            database.description = databaseToMerge.description
            database.descriptionChanged = databaseToMerge.descriptionChanged
        }
        if (database.defaultUserNameChanged.isBefore(databaseToMerge.defaultUserNameChanged)) {
            database.defaultUserName = databaseToMerge.defaultUserName
            database.defaultUserNameChanged = databaseToMerge.defaultUserNameChanged
        }
        if (database.keyLastChanged.isBefore(databaseToMerge.keyLastChanged)) {
            database.keyChangeRecDays = databaseToMerge.keyChangeRecDays
            database.keyChangeForceDays = databaseToMerge.keyChangeForceDays
            database.isKeyChangeForceOnce = databaseToMerge.isKeyChangeForceOnce
            database.keyLastChanged = databaseToMerge.keyLastChanged
        }
        if (database.recycleBinChanged.isBefore(databaseToMerge.recycleBinChanged)) {
            database.isRecycleBinEnabled = databaseToMerge.isRecycleBinEnabled
            database.recycleBinUUID = databaseToMerge.recycleBinUUID
            database.recycleBinChanged = databaseToMerge.recycleBinChanged
        }
        if (database.entryTemplatesGroupChanged.isBefore(databaseToMerge.entryTemplatesGroupChanged)) {
            database.entryTemplatesGroup = databaseToMerge.entryTemplatesGroup
            database.entryTemplatesGroupChanged = databaseToMerge.entryTemplatesGroupChanged
        }
        if (database.settingsChanged.isBefore(databaseToMerge.settingsChanged)) {
            database.color = databaseToMerge.color
            database.compressionAlgorithm = databaseToMerge.compressionAlgorithm
            database.historyMaxItems = databaseToMerge.historyMaxItems
            database.historyMaxSize = databaseToMerge.historyMaxSize
            database.encryptionAlgorithm = databaseToMerge.encryptionAlgorithm
            database.kdfEngine = databaseToMerge.kdfEngine
            database.settingsChanged = databaseToMerge.settingsChanged
        }

        val rootGroup = database.rootGroup
        val rootGroupId = rootGroup?.nodeId
        val rootGroupToMerge = databaseToMerge.rootGroup
        val rootGroupIdToMerge = rootGroupToMerge?.nodeId

        if (rootGroupId == null || rootGroupIdToMerge == null) {
            throw IOException("Database is not open")
        }

        // UUID of the root group to merge is unknown
        if (database.getGroupById(rootGroupIdToMerge) == null) {
            // Change it to copy children database root
            databaseToMerge.removeGroupIndex(rootGroupToMerge)
            rootGroupToMerge.nodeId = rootGroupId
            databaseToMerge.addGroupIndex(rootGroupToMerge)
        }

        // Merge root group
        if (rootGroup.lastModificationTime.isBefore(rootGroupToMerge.lastModificationTime)) {
            rootGroup.updateWith(rootGroupToMerge, updateParents = false)
        }
        // Merge children
        rootGroupToMerge.doForEachChild(
            object : NodeHandler<EntryKDBX>() {
                override fun operate(node: EntryKDBX): Boolean {
                    mergeEntry(node, databaseToMerge)
                    return true
                }
            },
            object : NodeHandler<GroupKDBX>() {
                override fun operate(node: GroupKDBX): Boolean {
                    mergeGroup(node, databaseToMerge)
                    return true
                }
            }
        )

        // Merge custom data in database header
        mergeCustomData(database.customData, databaseToMerge.customData)

        // Merge icons
        databaseToMerge.iconsManager.doForEachCustomIcon { iconImageCustom, binaryData ->
            val customIconUuid = iconImageCustom.uuid
            // If custom icon not present, add it
            val customIcon = database.iconsManager.getIcon(customIconUuid)
            if (customIcon == null) {
                database.addCustomIcon(
                    customIconUuid,
                    iconImageCustom.name,
                    iconImageCustom.lastModificationTime,
                    false
                ) { _, newBinaryData ->
                    binaryData.getInputDataStream(databaseToMerge.binaryCache).use { inputStream ->
                        newBinaryData?.getOutputDataStream(database.binaryCache).use { outputStream ->
                            inputStream.readAllBytes { buffer ->
                                outputStream?.write(buffer)
                            }
                        }
                    }
                }
            } else {
                val customIconModification = customIcon.lastModificationTime
                val customIconToMerge = databaseToMerge.iconsManager.getIcon(customIconUuid)
                val customIconModificationToMerge = customIconToMerge?.lastModificationTime
                if (customIconModification != null && customIconModificationToMerge != null) {
                    if (customIconModification.isBefore(customIconModificationToMerge)) {
                        customIcon.updateWith(customIconToMerge)
                    }
                } else if (customIconModificationToMerge != null) {
                    customIcon.updateWith(customIconToMerge)
                }
            }
        }

        // Manage deleted objects
        val deletedObjects = databaseToMerge.deletedObjects
        deletedObjects.forEach { deletedObject ->
            deleteEntry(deletedObject)
            deleteGroup(deletedObject, deletedObjects)
            deleteIcon(deletedObject)
            // Attachments are removed and optimized during the database save
        }
        mergeDeletedObjects(deletedObjects)
    }

    /**
     * Keep the deletion records of both databases, so that a third copy does not bring the elements back.
     * The record of an element which survived the merge is dropped.
     */
    private fun mergeDeletedObjects(deletedObjectsToMerge: Set<DeletedObject>) {
        deletedObjectsToMerge.forEach { deletedObjectToMerge ->
            val deletedObject = database.deletedObjects.find { it.uuid == deletedObjectToMerge.uuid }
            if (deletedObject == null) {
                database.addDeletedObject(deletedObjectToMerge)
            } else if (deletedObjectToMerge.deletionTime.isAfter(deletedObject.deletionTime)) {
                deletedObject.deletionTime = deletedObjectToMerge.deletionTime
            }
        }
        database.deletedObjects.removeAll {
            database.getEntryById(NodeIdUUID(it.uuid)) != null
                    || database.getGroupById(NodeIdUUID(it.uuid)) != null
                    || database.iconsManager.getIcon(it.uuid) != null
        }
    }

    /**
     * Delete an entry from the database with the [deletedEntry] id
     */
    private fun deleteEntry(deletedEntry: DeletedObject) {
        val databaseEntry = database.getEntryById(deletedEntry.uuid)
        if (databaseEntry != null
            && deletedEntry.deletionTime.isAfter(databaseEntry.lastModificationTime)) {
            database.removeEntryFrom(databaseEntry, databaseEntry.parent)
        }
    }

    /**
     * Check whether a node is in the list of deleted objects
     */
    private fun Set<DeletedObject>.containsNode(node: NodeVersioned<UUID, GroupKDBX, EntryKDBX>): Boolean {
        return this.any { it.uuid == node.nodeId.id }
    }

    /**
     * Check whether a node is not in the list of deleted objects
     */
    private fun Set<DeletedObject>.notContainsNode(node: NodeVersioned<UUID, GroupKDBX, EntryKDBX>): Boolean {
        return !this.containsNode(node)
    }

    /**
     * Get the first parent not deleted
     */
    private fun firstNotDeletedParent(
        node: NodeVersioned<UUID, GroupKDBX, EntryKDBX>,
        deletedObjects: Set<DeletedObject>
    ): GroupKDBX? {
        var parent = node.parent
        while (parent != null && deletedObjects.containsNode(parent)) {
            parent = parent.parent
        }
        return parent ?: database.rootGroup
    }

    /**
     * Delete a group from the database with the [deletedGroup] id
     * Recursively check whether a group to be deleted contains a node not to be deleted with [deletedObjects]
     * and move it to the first parent that has not been deleted.
     */
    private fun deleteGroup(deletedGroup: DeletedObject, deletedObjects: Set<DeletedObject>) {
        val databaseGroup = database.getGroupById(deletedGroup.uuid)
        if (databaseGroup != null
            && deletedGroup.deletionTime.isAfter(databaseGroup.lastModificationTime)) {
            // Must be in dedicated list to prevent modification collision
            val entriesToMove = mutableListOf<EntryKDBX>()
            databaseGroup.getChildEntries().forEach { child ->
                // If the child entry is not a deleted object,
                if (deletedObjects.notContainsNode(child)) {
                    entriesToMove.add(child)
                }
            }
            val groupsToMove = mutableListOf<GroupKDBX>()
            databaseGroup.getChildGroups().forEach { child ->
                // Move the group to the first parent not deleted
                // the deleted objects will take care of remove it later
                groupsToMove.add(child)
            }
            // For each node to move, move it
            // try to move the child entry in the first parent not deleted
            entriesToMove.forEach { child ->
                database.removeEntryFrom(child, child.parent)
                database.addEntryTo(
                    child,
                    firstNotDeletedParent(databaseGroup, deletedObjects)
                )
            }
            groupsToMove.forEach { child ->
                database.removeGroupFrom(child, child.parent)
                database.addGroupTo(
                    child,
                    firstNotDeletedParent(databaseGroup, deletedObjects)
                )
            }
            // Then delete the group
            database.removeGroupFrom(databaseGroup, databaseGroup.parent)
        }
    }

    /**
     * Delete an icon from the database with the [deletedIcon] id
     */
    private fun deleteIcon(deletedIcon: DeletedObject) {
        val deletedObjectId = deletedIcon.uuid
        val databaseIcon = database.iconsManager.getIcon(deletedObjectId)
        val databaseIconModificationTime = databaseIcon?.lastModificationTime
        if (databaseIcon != null
            && (databaseIconModificationTime == null
                    || (deletedIcon.deletionTime.isAfter(databaseIconModificationTime)))
        ) {
            database.removeCustomIcon(deletedObjectId)
        }
    }

    /**
     * Merge [customDataToMerge] in [customData]
     */
    private fun mergeCustomData(
        customData: CustomData,
        customDataToMerge: CustomData,
        keepExisting: Boolean = false
    ) {
        customDataToMerge.doForEachItems { customDataItemToMerge ->
            val customDataItem = customData.get(customDataItemToMerge.key)
            if (customDataItem == null) {
                customData.put(customDataItemToMerge)
            } else {
                val customDataItemModification = customDataItem.lastModificationTime
                val customDataItemToMergeModification = customDataItemToMerge.lastModificationTime
                if (customDataItemModification != null && customDataItemToMergeModification != null) {
                    if (customDataItemModification.isBefore(customDataItemToMergeModification)) {
                        customData.put(customDataItemToMerge)
                    }
                } else if (!keepExisting) {
                    customData.put(customDataItemToMerge)
                }
            }
        }
    }

    /**
     * Return the real parent in database from a group defined as parent
     * If the parent is null, simply return the root group
     * Guaranteed that a return group is linked to the database tree through its ancestors
     */
    private fun getAttachedParent(
        group: GroupKDBX?
    ): GroupKDBX {
        var realParent: GroupKDBX = database.rootGroup!!
        group?.let { parent ->
            val parentInDatabase = database.getGroupById(parent.nodeId)
            if (parentInDatabase == null) {
                realParent = GroupKDBX().apply {
                    updateWith(parent, updateParents = false)
                }
                database.addGroupTo(
                    realParent,
                    getAttachedParent(parent.parent)
                )
            } else {
                realParent = parentInDatabase
            }
        }
        return realParent
    }

    /**
     * Utility method to merge a KDBX entry
     */
    private fun mergeEntry(nodeToMerge: EntryKDBX, databaseToMerge: DatabaseKDBX) {
        val entryId = nodeToMerge.nodeId
        val entry = database.getEntryById(entryId)
        val deletedObject = database.getDeletedObject(entryId)

        databaseToMerge.getEntryById(entryId)?.let { srcEntryToMerge ->
            val entryToMerge = EntryKDBX().apply {
                updateWith(srcEntryToMerge, copyHistory = true, updateParents = false)
            }

            // Copy attachments in main pool, history included: they refer to the pool they come from
            (listOf(entryToMerge) + entryToMerge.getHistory()).forEach {
                moveAttachmentsToMainPool(it, databaseToMerge)
            }

            if (entry == null) {
                // If it's a deleted object, but another instance was updated
                // If entry parent to add exists and in current database
                if ((deletedObject == null
                    || deletedObject.deletionTime.isBefore(entryToMerge.lastModificationTime))) {
                    database.addEntryTo(entryToMerge, getAttachedParent(srcEntryToMerge.parent))
                }
            } else {
                // Merge independently custom data
                // Without times of their own, items follow the more recently modified entry
                mergeCustomData(entry.customData, entryToMerge.customData,
                    keepExisting = entry.lastModificationTime.isAfter(entryToMerge.lastModificationTime))
                // The location and the content change independently
                val moved = entry.locationChanged.isBefore(entryToMerge.locationChanged)
                val locationChanged = if (moved) entryToMerge.locationChanged else entry.locationChanged
                val previousParentGroup =
                    if (moved) entryToMerge.previousParentGroup else entry.previousParentGroup
                // Merge by modification time
                if (entry.lastModificationTime.isBefore(entryToMerge.lastModificationTime)) {
                    // Update entry with databaseEntryToMerge and merge history
                    entryToMerge.addHistoryFrom(entry)
                    entry.updateWith(entryToMerge, copyHistory = true, updateParents = false)
                } else if (entry.lastModificationTime.isAfter(entryToMerge.lastModificationTime)) {
                    entry.addHistoryFrom(entryToMerge)
                }
                entry.locationChanged = locationChanged
                entry.previousParentGroup = previousParentGroup
                if (moved) {
                    val newParent = getAttachedParent(srcEntryToMerge.parent)
                    database.removeEntryFrom(entry, entry.parent)
                    database.addEntryTo(entry, newParent)
                }
            }
        }
    }

    /**
     * Copy the attachments of [entry], which refer to the pool of [databaseToMerge], in the main pool
     */
    private fun moveAttachmentsToMainPool(entry: EntryKDBX, databaseToMerge: DatabaseKDBX) {
        val newAttachments = entry.getAttachments(databaseToMerge.attachmentPool).map { attachment ->
            val binarySize = attachment.binaryData.getSize()
            val binaryData = database.buildNewBinaryAttachment(
                isRAMSufficient.invoke(binarySize.toULong()),
                attachment.binaryData.isCompressed,
                attachment.binaryData.isProtected
            )
            attachment.binaryData.getInputDataStream(databaseToMerge.binaryCache).use { inputStream ->
                binaryData.getOutputDataStream(database.binaryCache).use { outputStream ->
                    inputStream.readAllBytes { buffer ->
                        outputStream.write(buffer)
                    }
                }
            }
            Attachment(attachment.name, binaryData)
        }
        entry.removeAttachments()
        newAttachments.forEach { entry.putAttachment(it, database.attachmentPool) }
    }

    /**
     * Utility method to merge a history from an [entryA]
     */
    private fun EntryKDBX.addHistoryFrom(entryA: EntryKDBX) {
        // Keep entry as history if already not present
        entryA.getHistory().forEach { history ->
            // If history not present
            if (!this.getHistory().any {
                    it.lastModificationTime == history.lastModificationTime
                }) {
                this.addEntryToHistory(history)
            }
        }
        // Last entry not present
        if (this.getHistory().find {
                it.lastModificationTime == entryA.lastModificationTime
            } == null) {
            val history = EntryKDBX().apply {
                updateWith(entryA, copyHistory = false, updateParents = false)
                parent = null
            }
            this.addEntryToHistory(history)
        }
    }

    /**
     * Utility method to merge a KDBX group
     */
    private fun mergeGroup(nodeToMerge: GroupKDBX, databaseToMerge: DatabaseKDBX) {
        val groupId = nodeToMerge.nodeId
        val group = database.getGroupById(groupId)
        val deletedObject = database.getDeletedObject(groupId)

        databaseToMerge.getGroupById(groupId)?.let { srcGroupToMerge ->
            val groupToMerge = GroupKDBX().apply {
                updateWith(srcGroupToMerge, updateParents = false)
            }

            if (group == null) {
                // If group parent to add exists and in current database
                if ((deletedObject == null
                    || deletedObject.deletionTime.isBefore(groupToMerge.lastModificationTime))) {
                    database.addGroupTo(groupToMerge, getAttachedParent(srcGroupToMerge.parent))
                }
            } else {
                // Merge independently custom data
                mergeCustomData(group.customData, groupToMerge.customData)
                // The location and the content change independently
                val moved = group.locationChanged.isBefore(groupToMerge.locationChanged)
                val locationChanged = if (moved) groupToMerge.locationChanged else group.locationChanged
                val previousParentGroup =
                    if (moved) groupToMerge.previousParentGroup else group.previousParentGroup
                // Merge by modification time
                if (group.lastModificationTime.isBefore(groupToMerge.lastModificationTime)) {
                    group.updateWith(groupToMerge, updateParents = false)
                }
                group.locationChanged = locationChanged
                group.previousParentGroup = previousParentGroup
                // Update the current group location, the root group has none
                if (moved && group.parent != null) {
                    val newParent = getAttachedParent(srcGroupToMerge.parent)
                    // Opposite moves on both sides must not detach the groups from the tree
                    if (!newParent.isContainedIn(group)) {
                        database.removeGroupFrom(group, group.parent)
                        database.addGroupTo(group, newParent)
                    }
                }
            }
        }
    }
}
