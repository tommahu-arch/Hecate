package io.hecate.auth.adapters

import android.content.Context
import io.hecate.auth.database.element.Tags
import com.tokenautocomplete.FilteredArrayAdapter

class TagsProposalAdapter(context: Context, proposal: Tags?)
    : FilteredArrayAdapter<String>(
    context,
    android.R.layout.simple_list_item_1,
    (proposal ?: Tags()).toStringList()
) {

    override fun keepObject(obj: String, mask: String?): Boolean {
        if (mask == null)
            return false
        return obj.contains(mask, true)
    }
}