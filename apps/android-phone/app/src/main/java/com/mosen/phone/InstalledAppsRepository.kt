package com.mosen.phone

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

enum class BotAppCategory(val label: String) {
    Social("社交沟通"),
    Life("外卖出行"),
    Shopping("购物攻略"),
    Work("效率工具"),
    Other("全部应用"),
}

data class LauncherAppEntry(
    val packageName: String,
    val label: String,
    val category: BotAppCategory,
    val isAiRecommended: Boolean,
)

/**
 * Asynchronous, off-main-thread installed app index + bounded LRU icon cache
 * powering the Mosen Bot Phone Launcher's AI Toolbox & full app drawer at 60fps.
 */
object InstalledAppsRepository {
    private val iconCache = object : LruCache<String, ImageBitmap>(96) {}

    @Volatile private var cachedApps: List<LauncherAppEntry>? = null

    suspend fun loadApps(context: Context, forceRefresh: Boolean = false): List<LauncherAppEntry> =
        withContext(Dispatchers.IO) {
            if (!forceRefresh) {
                cachedApps?.let { return@withContext it }
            }
            val pm = context.packageManager
            val mainIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            val resolved = runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.queryIntentActivities(mainIntent, PackageManager.ResolveInfoFlags.of(0))
                } else {
                    @Suppress("DEPRECATION")
                    pm.queryIntentActivities(mainIntent, 0)
                }
            }.getOrDefault(emptyList())

            val ownPkg = context.packageName
            val seen = HashSet<String>()
            val list = ArrayList<LauncherAppEntry>(resolved.size)
            for (ri in resolved) {
                val pkg = ri.activityInfo?.packageName ?: continue
                if (pkg == ownPkg || !seen.add(pkg)) continue
                val label = runCatching { ri.loadLabel(pm)?.toString()?.trim() }.getOrNull().orEmpty()
                    .ifEmpty { pkg }
                val cat = classify(pkg, label)
                list.add(
                    LauncherAppEntry(
                        packageName = pkg,
                        label = label,
                        category = cat,
                        isAiRecommended = cat != BotAppCategory.Other,
                    ),
                )
            }
            list.sortWith(compareBy<LauncherAppEntry> { !it.isAiRecommended }.thenBy { it.category.ordinal }.thenBy { it.label.lowercase() })
            cachedApps = list
            list
        }

    suspend fun loadIcon(context: Context, packageName: String, sizePx: Int = 96): ImageBitmap? =
        withContext(Dispatchers.IO) {
            iconCache.get(packageName)?.let { return@withContext it }
            val drawable = runCatching {
                context.packageManager.getApplicationIcon(packageName)
            }.getOrNull() ?: return@withContext null
            val bmp = drawableToScaledBitmap(drawable, sizePx) ?: return@withContext null
            val img = bmp.asImageBitmap()
            iconCache.put(packageName, img)
            img
        }

    internal fun classify(packageName: String, label: String): BotAppCategory {
        val pkg = packageName.lowercase()
        val name = label.lowercase()
        return when {
            pkg in SOCIAL_PKGS || name.containsAny("微信", "wechat", "钉钉", "飞书", "企微", "qq", "telegram", "whatsapp", "短信", "信息") ->
                BotAppCategory.Social
            pkg in LIFE_PKGS || name.containsAny("美团", "饿了么", "点评", "高德", "百度地图", "滴滴", "打车", "12306", "携程", "飞猪", "航旅", "麦当劳", "瑞幸", "星巴克") ->
                BotAppCategory.Life
            pkg in SHOP_PKGS || name.containsAny("淘宝", "天猫", "京东", "拼多多", "小红书", "抖音", "闲鱼", "得物", "盒马", "山姆") ->
                BotAppCategory.Shopping
            pkg in WORK_PKGS || name.containsAny("日历", "时钟", "闹钟", "邮件", "mail", "备忘录", "笔记", "chrome", "浏览器", "文件", "设置") ->
                BotAppCategory.Work
            else -> BotAppCategory.Other
        }
    }

    private fun String.containsAny(vararg needles: String): Boolean = needles.any { this.contains(it) }

    private fun drawableToScaledBitmap(drawable: Drawable, sizePx: Int): Bitmap? {
        return runCatching {
            if (drawable is BitmapDrawable && drawable.bitmap != null && !drawable.bitmap.isRecycled) {
                val src = drawable.bitmap
                if (src.width <= sizePx && src.height <= sizePx) return src
                return Bitmap.createScaledBitmap(src, sizePx, sizePx, true)
            }
            val bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            drawable.setBounds(0, 0, sizePx, sizePx)
            drawable.draw(canvas)
            bmp
        }.getOrNull()
    }

    private val SOCIAL_PKGS = setOf(
        "com.tencent.mm",
        "com.tencent.wework",
        "com.tencent.mobileqq",
        "com.alibaba.android.rimet",
        "com.ss.android.lark",
        "org.telegram.messenger",
        "com.whatsapp",
    )
    private val LIFE_PKGS = setOf(
        "com.sankuai.meituan",
        "me.ele",
        "com.dianping.v1",
        "com.autonavi.minimap",
        "com.baidu.BaiduMap",
        "com.sdu.didi.psnger",
        "com.MobileTicket",
        "ctrip.android.view",
    )
    private val SHOP_PKGS = setOf(
        "com.taobao.taobao",
        "com.jingdong.app.mall",
        "com.xunmeng.pinduoduo",
        "com.xingin.xhs",
        "com.ss.android.ugc.aweme",
        "com.taobao.idlefish",
    )
    private val WORK_PKGS = setOf(
        "com.android.chrome",
        "com.android.settings",
        "com.google.android.calendar",
        "com.android.calendar",
        "com.google.android.gm",
    )
}
