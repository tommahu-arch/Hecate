package io.hecate.auth.favicon

import android.content.Context
import android.content.Intent
import android.content.res.Resources
import android.graphics.Canvas
import android.graphics.Paint
import android.util.Xml
import androidx.core.content.res.ResourcesCompat
import androidx.core.graphics.createBitmap
import org.xmlpull.v1.XmlPullParser
import java.io.ByteArrayOutputStream

/**
 * The icon packs made for launchers which are installed on the device. Only their images
 * and lists of names are read, never their code. All functions block.
 */
class AndroidIconPacks(context: Context) {

    class Pack(val packageName: String, val label: String)

    /** [apps] are the packages this drawable stands for */
    class Icon(val drawable: String, val apps: Set<String>)

    private val packageManager = context.applicationContext.packageManager

    fun installed(): List<Pack> = ACTIONS
        .flatMap { packageManager.queryIntentActivities(Intent(it), 0) }
        .map { it.activityInfo.packageName }
        .distinct()
        .map { name ->
            val label = runCatching {
                packageManager.getApplicationLabel(packageManager.getApplicationInfo(name, 0)).toString()
            }.getOrDefault(name)
            Pack(name, label)
        }
        .sortedBy { it.label.lowercase() }

    fun icons(pack: Pack): List<Icon> = try {
        val resources = packageManager.getResourcesForApplication(pack.packageName)
        val apps = LinkedHashMap<String, MutableSet<String>>()
        // The list of the images, then which applications they are for
        parse(resources, pack.packageName, "drawable") { parser ->
            parser.getAttributeValue(null, "drawable")?.let { apps.getOrPut(it) { mutableSetOf() } }
        }
        parse(resources, pack.packageName, "appfilter") { parser ->
            val drawable = parser.getAttributeValue(null, "drawable") ?: return@parse
            val component = parser.getAttributeValue(null, "component") ?: return@parse
            val app = component.substringAfter('{', "").substringBefore('/')
            apps.getOrPut(drawable) { mutableSetOf() }.apply { if (app.isNotEmpty()) add(app) }
        }
        apps.map { Icon(it.key, it.value) }.sortedBy { it.drawable }
    } catch (e: Exception) {
        emptyList()
    }

    private fun parse(resources: Resources, packageName: String, name: String,
                      item: (XmlPullParser) -> Unit) {
        fun read(parser: XmlPullParser) {
            var count = 0
            while (parser.next() != XmlPullParser.END_DOCUMENT && count < MAX_ITEMS) {
                if (parser.eventType == XmlPullParser.START_TAG && parser.name == "item") {
                    item(parser)
                    count++
                }
            }
        }
        runCatching {
            @Suppress("DiscouragedApi")
            val id = resources.getIdentifier(name, "xml", packageName)
            if (id != 0)
                resources.getXml(id).use { read(it) }
            else
                resources.assets.open("$name.xml").use { input ->
                    read(Xml.newPullParser().apply { setInput(input, null) })
                }
        }
    }

    /**
     * The icon as a PNG, on a disc of [background] if it is not null: many packs are white
     */
    fun render(pack: Pack, icon: Icon, background: Int?): ByteArray? = try {
        val resources = packageManager.getResourcesForApplication(pack.packageName)
        @Suppress("DiscouragedApi")
        val id = resources.getIdentifier(icon.drawable, "drawable", pack.packageName)
        ResourcesCompat.getDrawable(resources, id, null)?.let { drawable ->
            val bitmap = createBitmap(SIZE, SIZE)
            val canvas = Canvas(bitmap)
            val margin = if (background == null) 0 else SIZE / 7
            if (background != null)
                canvas.drawCircle(SIZE / 2f, SIZE / 2f, SIZE / 2f,
                    Paint(Paint.ANTI_ALIAS_FLAG).apply { color = background })
            drawable.setBounds(margin, margin, SIZE - margin, SIZE - margin)
            drawable.draw(canvas)
            ByteArrayOutputStream().also {
                bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
            }.toByteArray()
        }
    } catch (e: Exception) {
        null
    } catch (e: OutOfMemoryError) {
        null
    }

    companion object {
        private const val SIZE = 128
        private const val MAX_ITEMS = 200_000
        private val ACTIONS = listOf(
            "org.adw.launcher.THEMES",
            "com.novalauncher.THEME",
            "com.anddoes.launcher.THEME"
        )

        /** Drawables are named like `some_service` */
        fun resourceName(text: String): String =
            text.trim().lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_')

        /**
         * The icon of an entry: of the same application, else of the same name
         */
        fun match(icons: List<Icon>, title: String, url: String): Icon? {
            if (url.startsWith(APP_SCHEME)) {
                val app = url.removePrefix(APP_SCHEME).substringBefore('/')
                icons.firstOrNull { app in it.apps }?.let { return it }
            }
            val label = FaviconFetcher.siteUrl(url)?.host?.removePrefix("www.")
                ?.split('.')?.dropLast(1)?.lastOrNull()
            val byName = icons.associateBy { it.drawable }
            return listOfNotNull(title, label).map(::resourceName)
                .firstNotNullOfOrNull { byName[it] }
        }

        private const val APP_SCHEME = "androidapp://"
    }
}
