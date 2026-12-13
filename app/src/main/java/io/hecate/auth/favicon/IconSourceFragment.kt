package io.hecate.auth.favicon

import android.graphics.BitmapFactory
import android.graphics.Color
import android.os.Bundle
import android.util.LruCache
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.GridView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.TextView
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.lifecycleScope
import io.hecate.auth.R
import io.hecate.auth.database.element.node.NodeIdUUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

/**
 * A tab of the icon picker: the icons of the Aegis pack, or those of an installed Android pack,
 * with the one matching the entry first
 */
class IconSourceFragment : Fragment() {

    private class Item(val label: String, val search: String, val key: String, val render: () -> ByteArray?)

    private val viewModel: IconViewModel by activityViewModels()
    private val androidPacks by lazy { AndroidIconPacks(requireContext()) }
    private val images = LruCache<String, ByteArray>(300)

    private var items: List<Item> = emptyList()
    private var shown: List<Item> = emptyList()
    private var background: Int? = BACKGROUNDS.first()

    private lateinit var search: EditText
    private lateinit var message: TextView
    private lateinit var download: Button

    private val fromAndroid get() = requireArguments().getBoolean(ANDROID)
    private val entryTitle get() = requireActivity().intent.getStringExtra(EXTRA_TITLE).orEmpty()
    private val entryUrl get() = requireActivity().intent.getStringExtra(EXTRA_URL).orEmpty()

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val context = requireContext()
        val space = (12 * resources.displayMetrics.density).toInt()
        search = EditText(context).apply {
            setHint(R.string.search)
            setSingleLine()
            doAfterTextChanged { filter() }
        }
        message = TextView(context)
        download = Button(context).apply {
            setText(R.string.download)
            visibility = View.GONE
            setOnClickListener { downloadPack() }
        }
        val grid = GridView(context).apply {
            numColumns = GridView.AUTO_FIT
            columnWidth = (96 * resources.displayMetrics.density).toInt()
            stretchMode = GridView.STRETCH_COLUMN_WIDTH
            clipToPadding = false
            setPadding(0, space, 0, 8 * space)
            adapter = this@IconSourceFragment.adapter
            setOnItemClickListener { _, _, position, _ -> choose(shown[position]) }
        }
        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(space, space, space, 0)
            if (fromAndroid) addView(androidSelectors())
            addView(search)
            addView(message)
            addView(download)
            addView(grid, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        }
    }

    private var packs: List<AndroidIconPacks.Pack> = emptyList()
    private lateinit var packSelector: Spinner

    private fun androidSelectors(): View {
        val context = requireContext()
        packSelector = Spinner(context)
        val backgrounds = Spinner(context).apply {
            adapter = spinnerAdapter(resources.getStringArray(R.array.icon_backgrounds).toList())
            onItemSelectedListener = onSelected { position ->
                if (this@IconSourceFragment.background != BACKGROUNDS[position]) {
                    this@IconSourceFragment.background = BACKGROUNDS[position]
                    images.evictAll()
                    this@IconSourceFragment.adapter.notifyDataSetChanged()
                }
            }
        }
        return LinearLayout(context).apply {
            addView(packSelector, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 2f))
            addView(backgrounds, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        }
    }

    private fun spinnerAdapter(labels: List<String>) =
        ArrayAdapter(requireContext(), android.R.layout.simple_spinner_item, labels).apply {
            setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        }

    private fun onSelected(action: (Int) -> Unit) = object : AdapterView.OnItemSelectedListener {
        override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) = action(position)
        override fun onNothingSelected(parent: AdapterView<*>?) {}
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        items = emptyList()
        message.setText(R.string.icon_searching)
        if (fromAndroid) viewLifecycleOwner.lifecycleScope.launch {
            packs = withContext(Dispatchers.IO) { androidPacks.installed() }
            if (packs.isEmpty()) message.setText(R.string.icon_android_none)
            else {
                packSelector.adapter = spinnerAdapter(packs.map { it.label })
                packSelector.onItemSelectedListener = onSelected { showAndroidPack(packs[it]) }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // The pack can be installed or removed while this tab is hidden
        if (!fromAndroid && items.isEmpty()) showAegisPack()
    }

    private fun showAndroidPack(pack: AndroidIconPacks.Pack) {
        message.setText(R.string.icon_searching)
        images.evictAll()
        viewLifecycleOwner.lifecycleScope.launch {
            val icons = withContext(Dispatchers.IO) { androidPacks.icons(pack) }
            val match = AndroidIconPacks.match(icons, entryTitle, entryUrl)
            items = (listOfNotNull(match) + icons.filter { it !== match }).map { icon ->
                Item(icon.drawable.replace('_', ' '), icon.drawable + " " + icon.apps.joinToString(" "), icon.drawable) {
                    androidPacks.render(pack, icon, background)
                }
            }
            message.text = if (items.isEmpty()) getString(R.string.icon_android_unreadable) else ""
            filter()
        }
    }

    private fun showAegisPack() {
        viewLifecycleOwner.lifecycleScope.launch {
            val pack = withContext(Dispatchers.IO) { viewModel.store.pack() }
            if (pack == null) {
                message.setText(R.string.icon_pack_needed)
                download.visibility = View.VISIBLE
                return@launch
            }
            download.visibility = View.GONE
            val site = FaviconFetcher.siteUrl(entryUrl)
            val match = pack.match(entryTitle, null, site?.host, site?.let { viewModel.baseDomain(it.host) })
            items = (listOfNotNull(match) + pack.icons.filter { it !== match }).map { icon ->
                Item(icon.name, (listOf(icon.name) + icon.issuers).joinToString(" "), icon.file) {
                    viewModel.store.read(icon)?.let(FaviconIcons::render)
                }
            }
            message.text = pack.name
            filter()
        }
    }

    private fun downloadPack() {
        download.isEnabled = false
        message.setText(R.string.icon_searching)
        viewLifecycleOwner.lifecycleScope.launch {
            val installed = withContext(Dispatchers.IO) {
                try {
                    viewModel.store.installDefault()
                } catch (e: IOException) {
                    null
                }
            }
            download.isEnabled = true
            if (installed == null) message.setText(R.string.icon_pack_failed)
            else showAegisPack()
        }
    }

    private fun filter() {
        val query = search.text.toString().trim()
        shown = if (query.isEmpty()) items else items.filter { it.search.contains(query, ignoreCase = true) }
        adapter.notifyDataSetChanged()
    }

    private fun image(item: Item): ByteArray? =
        images.get(item.key) ?: item.render()?.also { images.put(item.key, it) }

    private fun choose(item: Item) {
        image(item)?.let { viewModel.deliver(NodeIdUUID(), it) }
    }

    private val adapter = object : BaseAdapter() {
        override fun getCount() = shown.size
        override fun getItem(position: Int) = shown[position]
        override fun getItemId(position: Int) = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val density = resources.displayMetrics.density
            val cell = convertView as? LinearLayout ?: LinearLayout(parent.context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                val size = (48 * density).toInt()
                setPadding(0, (8 * density).toInt(), 0, (8 * density).toInt())
                addView(ImageView(context), LinearLayout.LayoutParams(size, size))
                addView(TextView(context).apply {
                    textSize = 12f
                    gravity = Gravity.CENTER_HORIZONTAL
                    setLines(2)
                })
            }
            val item = shown[position]
            (cell.getChildAt(0) as ImageView).setImageBitmap(
                image(item)?.let { BitmapFactory.decodeByteArray(it, 0, it.size) })
            (cell.getChildAt(1) as TextView).text = item.label
            return cell
        }
    }

    companion object {
        const val EXTRA_TITLE = "EXTRA_ENTRY_TITLE"
        const val EXTRA_URL = "EXTRA_ENTRY_URL"
        private const val ANDROID = "android"

        /** In the order of R.array.icon_backgrounds */
        private val BACKGROUNDS = listOf<Int?>(
            Color.rgb(0x30, 0x30, 0x30), Color.rgb(0x15, 0x65, 0xC0), Color.rgb(0x2E, 0x7D, 0x32),
            Color.rgb(0xC6, 0x28, 0x28), Color.rgb(0x6A, 0x1B, 0x9A), null
        )

        fun instance(android: Boolean) = IconSourceFragment().apply {
            arguments = Bundle().apply { putBoolean(ANDROID, android) }
        }
    }
}
