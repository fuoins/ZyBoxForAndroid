package io.nekohasekai.sagernet.ui

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.os.SystemClock
import android.provider.OpenableColumns
import android.text.SpannableStringBuilder
import android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
import android.text.format.Formatter
import android.text.style.ForegroundColorSpan
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.widget.PopupMenu
import androidx.appcompat.widget.SearchView
import androidx.appcompat.widget.Toolbar
import androidx.core.net.toUri
import androidx.core.view.isGone
import androidx.core.view.isVisible
import androidx.core.view.size
import androidx.fragment.app.Fragment
import androidx.preference.PreferenceDataStore
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.adapter.FragmentStateAdapter
import androidx.viewpager2.widget.ViewPager2
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.tabs.TabLayout
import com.google.android.material.tabs.TabLayoutMediator
import io.nekohasekai.sagernet.GroupOrder
import io.nekohasekai.sagernet.GroupType
import io.nekohasekai.sagernet.Key
import io.nekohasekai.sagernet.R
import io.nekohasekai.sagernet.SagerNet
import io.nekohasekai.sagernet.aidl.TrafficData
import io.nekohasekai.sagernet.bg.BaseService
import io.nekohasekai.sagernet.bg.proto.UrlTest
import io.nekohasekai.sagernet.database.DataStore
import io.nekohasekai.sagernet.database.GroupManager
import io.nekohasekai.sagernet.database.ProfileManager
import io.nekohasekai.sagernet.database.ProxyEntity
import io.nekohasekai.sagernet.database.ProxyGroup
import io.nekohasekai.sagernet.database.SagerDatabase
import io.nekohasekai.sagernet.database.preference.OnPreferenceDataStoreChangeListener
import io.nekohasekai.sagernet.databinding.LayoutProfileListBinding
import io.nekohasekai.sagernet.databinding.LayoutProgressListBinding
import io.nekohasekai.sagernet.fmt.AbstractBean
import io.nekohasekai.sagernet.fmt.toUniversalLink
import io.nekohasekai.sagernet.group.GroupUpdater
import io.nekohasekai.sagernet.group.RawUpdater
import io.nekohasekai.sagernet.ktx.FixedGridLayoutManager
import io.nekohasekai.sagernet.ktx.FixedLinearLayoutManager
import io.nekohasekai.sagernet.ktx.Logs
import io.nekohasekai.sagernet.ktx.SubscriptionFoundException
import io.nekohasekai.sagernet.ktx.alert
import io.nekohasekai.sagernet.ktx.app
import io.nekohasekai.sagernet.ktx.applyDefaultValues
import io.nekohasekai.sagernet.ktx.dp2px
import io.nekohasekai.sagernet.ktx.getColorAttr
import io.nekohasekai.sagernet.ktx.getColour
import io.nekohasekai.sagernet.ktx.isIpAddress
import io.nekohasekai.sagernet.ktx.onMainDispatcher
import io.nekohasekai.sagernet.ktx.readableMessage
import io.nekohasekai.sagernet.ktx.runOnDefaultDispatcher
import io.nekohasekai.sagernet.ktx.runOnLifecycleDispatcher
import io.nekohasekai.sagernet.ktx.runOnMainDispatcher
import io.nekohasekai.sagernet.ktx.scrollTo
import io.nekohasekai.sagernet.ktx.showAllowingStateLoss
import io.nekohasekai.sagernet.ktx.snackbar
import io.nekohasekai.sagernet.ktx.startFilesForResult
import io.nekohasekai.sagernet.ktx.tryToShow
import io.nekohasekai.sagernet.plugin.PluginManager
import io.nekohasekai.sagernet.ui.profile.ChainSettingsActivity
import io.nekohasekai.sagernet.ui.profile.HttpSettingsActivity
import io.nekohasekai.sagernet.ui.profile.HysteriaSettingsActivity
import io.nekohasekai.sagernet.ui.profile.MieruSettingsActivity
import io.nekohasekai.sagernet.ui.profile.NaiveSettingsActivity
import io.nekohasekai.sagernet.ui.profile.SSHSettingsActivity
import io.nekohasekai.sagernet.ui.profile.ShadowsocksSettingsActivity
import io.nekohasekai.sagernet.ui.profile.SocksSettingsActivity
import io.nekohasekai.sagernet.ui.profile.TrojanGoSettingsActivity
import io.nekohasekai.sagernet.ui.profile.TrojanSettingsActivity
import io.nekohasekai.sagernet.ui.profile.TuicSettingsActivity
import io.nekohasekai.sagernet.ui.profile.VMessSettingsActivity
import io.nekohasekai.sagernet.ui.profile.WireGuardSettingsActivity
import io.nekohasekai.sagernet.widget.MultiQRCodeDialog
import io.nekohasekai.sagernet.widget.QRCodeDialog
import io.nekohasekai.sagernet.widget.UndoSnackbarManager
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import moe.matsuri.nb4a.Protocols
import moe.matsuri.nb4a.Protocols.getProtocolColor
import moe.matsuri.nb4a.Protocols.strictDedupKey
import moe.matsuri.nb4a.proxy.anytls.AnyTLSSettingsActivity
import moe.matsuri.nb4a.proxy.config.ConfigSettingActivity
import moe.matsuri.nb4a.proxy.shadowtls.ShadowTLSSettingsActivity
import moe.matsuri.nb4a.ui.ConnectionTestNotification
import okhttp3.internal.closeQuietly
import java.net.InetSocketAddress
import java.net.Socket
import java.net.UnknownHostException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.ZipInputStream

class ConfigurationFragment @JvmOverloads constructor(
    val select: Boolean = false, val selectedItem: ProxyEntity? = null, val titleRes: Int = 0
) : ToolbarFragment(R.layout.layout_group_list),
    PopupMenu.OnMenuItemClickListener,
    Toolbar.OnMenuItemClickListener,
    SearchView.OnQueryTextListener,
    OnPreferenceDataStoreChangeListener {

    interface SelectCallback {
        fun returnProfile(profileId: Long)
    }

    // ===== ZyBox: 多选模式 =====
    var multiSelectMode = false
        private set
    val multiSelectedIds = LinkedHashSet<Long>()
    // ZyBox: 区间选择模式——点击"区间"按钮进入，点击两个节点选中区间（含两端），选中后自动退出
    var multiRangeMode = false
    var multiRangeAnchor: Long? = null

    fun refreshMultiSelectMenu() {
        // ZyBox: 不重建菜单，仅切换多选/普通 items 可见性（重建会丢失排序与外观的 item 监听器）
        val on = multiSelectMode
        toolbar.menu.findItem(R.id.action_scroll_top)?.isVisible = !on
        toolbar.menu.findItem(R.id.action_refresh)?.isVisible = !on
        toolbar.menu.findItem(R.id.action_search)?.isVisible = !on
        toolbar.menu.findItem(R.id.action_add)?.isVisible = !on
        toolbar.menu.findItem(R.id.action_misc)?.isVisible = !on
        toolbar.menu.findItem(R.id.action_multi_select)?.isVisible = !on
        toolbar.menu.findItem(R.id.action_multi_select_all)?.isVisible = on
        toolbar.menu.findItem(R.id.action_multi_select_invert)?.isVisible = on
        toolbar.menu.findItem(R.id.action_multi_select_exit)?.isVisible = on
        toolbar.menu.findItem(R.id.action_multi_misc)?.isVisible = on
        toolbar.menu.findItem(R.id.action_multi_range)?.isVisible = on
        if (!on) {
            toolbar.menu.findItem(R.id.action_toggle_auto_test)?.isChecked = DataStore.autoTestOnConnect
            toolbar.menu.findItem(R.id.action_auto_test_retry)?.isChecked = DataStore.autoTestRetry
            toolbar.menu.findItem(R.id.action_toggle_sync_ping)?.isChecked = DataStore.syncPingOnTest
            toolbar.menu.findItem(R.id.action_toggle_sync_ping_fail)?.isChecked = DataStore.syncPingFailed
            toolbar.menu.findItem(R.id.action_global_mode)?.isChecked = DataStore.globalMode
        }
    }

    private fun enterMultiSelect() {
        multiSelectMode = true
        multiSelectedIds.clear()
        multiRangeMode = false
        multiRangeAnchor = null
        refreshMultiSelectMenu()
        adapter.groupFragments[DataStore.selectedGroup]?.adapter?.notifyDataSetChanged()
        snackbar(getString(R.string.multi_select_hint)).show()
    }

    private fun exitMultiSelect() {
        multiSelectMode = false
        multiSelectedIds.clear()
        multiRangeMode = false
        multiRangeAnchor = null
        refreshMultiSelectMenu()
        adapter.groupFragments[DataStore.selectedGroup]?.adapter?.notifyDataSetChanged()
    }

    private fun multiLink(profile: ProxyEntity, withPing: Boolean, sn: Boolean): String {
        return when {
            sn -> profile.requireBean().toUniversalLink()
            withPing -> profile.toStdLink(compact = true) + profile.pingExportSuffix()
            else -> profile.toStdLink()
        }
    }

    // ZyBox: 批量删除确认与执行（toDelete 为待删配置）
    private suspend fun confirmMultiDelete(
        toDelete: List<ProxyEntity>, messagePrefix: String,
        emptyHint: Int = R.string.action_export_err
    ) {
        if (toDelete.isEmpty()) {
            snackbar(getString(emptyHint)).show()
            return
        }
        onMainDispatcher {
            MaterialAlertDialogBuilder(requireContext()).setTitle(R.string.confirm)
                .setMessage(
                    messagePrefix + "\n" +
                            toDelete.mapIndexedNotNull { index, proxyEntity ->
                                if (index < 20) proxyEntity.displayName()
                                else if (index == 20) "......"
                                else null
                            }.joinToString("\n")
                )
                .setPositiveButton(R.string.yes) { _, _ ->
                    for (profile in toDelete) {
                        adapter.groupFragments[DataStore.selectedGroup]?.adapter?.apply {
                            val index = configurationIdList.indexOf(profile.id)
                            if (index >= 0) {
                                configurationIdList.removeAt(index)
                                configurationList.remove(profile.id)
                                notifyItemRemoved(index)
                            }
                        }
                    }
                    multiSelectedIds.removeAll(toDelete.map { it.id })
                    runOnDefaultDispatcher {
                        for (profile in toDelete) {
                            ProfileManager.deleteProfile2(profile.groupId, profile.id)
                        }
                    }
                    adapter.groupFragments[DataStore.selectedGroup]?.adapter?.notifyDataSetChanged()
                }
                .setNegativeButton(R.string.no, null)
                .show()
        }
    }

    private fun multiClearTraffic() {
        runOnDefaultDispatcher {
            val profiles = selectedProfiles()
            val toClear = mutableListOf<ProxyEntity>()
            for (profile in profiles) {
                if (profile.tx != 0L || profile.rx != 0L) {
                    profile.tx = 0
                    profile.rx = 0
                    toClear.add(profile)
                }
            }
            if (toClear.isNotEmpty()) ProfileManager.updateProfile(toClear)
        }
    }

    private fun multiRemoveDuplicate(strict: Boolean) {
        runOnDefaultDispatcher {
            val profiles = selectedProfiles()
            val toClear = mutableListOf<ProxyEntity>()
            if (strict) {
                val uniqueKeys = HashSet<String>()
                for (pf in profiles) {
                    val key = pf.requireBean().strictDedupKey()
                    if (!uniqueKeys.add(key)) toClear += pf
                }
            } else {
                val uniqueProxies = LinkedHashSet<Protocols.Deduplication>()
                for (pf in profiles) {
                    val proxy = Protocols.Deduplication(pf.requireBean(), pf.displayType())
                    if (!uniqueProxies.add(proxy)) toClear += pf
                }
            }
            confirmMultiDelete(
                toClear, getString(R.string.delete_confirm_prompt),
                if (strict) R.string.no_duplicate_strict else R.string.no_duplicate
            )
        }
    }

    private fun multiClearResults() {
        runOnDefaultDispatcher {
            val profiles = selectedProfiles()
            val toClear = mutableListOf<ProxyEntity>()
            for (profile in profiles) {
                if (profile.status != 0) {
                    profile.status = 0
                    profile.ping = 0
                    profile.error = null
                    toClear.add(profile)
                }
            }
            if (toClear.isNotEmpty()) ProfileManager.updateProfile(toClear)
        }
    }

    private fun multiDeleteUnavailable() {
        runOnDefaultDispatcher {
            val profiles = selectedProfiles()
            val toDelete = mutableListOf<ProxyEntity>()
            for (profile in profiles) {
                if (profile.status != 0 && profile.status != 1) toDelete.add(profile)
            }
            confirmMultiDelete(toDelete, getString(R.string.delete_confirm_prompt))
        }
    }

    private fun multiQr(withPing: Boolean, sn: Boolean) {
        runOnDefaultDispatcher {
            val profiles = selectedProfiles()
            if (profiles.isEmpty()) {
                onMainDispatcher { snackbar(getString(R.string.action_export_err)).show() }
                return@runOnDefaultDispatcher
            }
            val links = profiles.mapNotNull { pf ->
                val name = pf.displayName() ?: return@mapNotNull null
                name to multiLink(pf, withPing, sn)
            }
            onMainDispatcher {
                MultiQRCodeDialog(links).showAllowingStateLoss(parentFragmentManager)
            }
        }
    }

    private fun multiClipboard(withPing: Boolean, sn: Boolean) {
        val text = selectedProfiles().joinToString("\n") { multiLink(it, withPing, sn) }
        if (text.isEmpty()) {
            snackbar(getString(R.string.action_export_err)).show()
            return
        }
        val success = SagerNet.trySetPrimaryClip(text)
        (activity as MainActivity).snackbar(
            if (success) R.string.action_export_msg else R.string.action_export_err
        ).show()
    }

    private fun currentGroupProfiles(): List<ProxyEntity> {
        return SagerDatabase.proxyDao.getByGroup(DataStore.currentGroupId())
    }

    private fun selectedProfiles(): List<ProxyEntity> {
        val ids = multiSelectedIds
        if (ids.isEmpty()) return emptyList()
        return currentGroupProfiles().filter { it.id in ids }
    }

    lateinit var adapter: GroupPagerAdapter
    lateinit var tabLayout: TabLayout
    lateinit var groupPager: ViewPager2

    val alwaysShowAddress by lazy { DataStore.alwaysShowAddress }

    fun getCurrentGroupFragment(): GroupFragment? {
        return try {
            childFragmentManager.findFragmentByTag("f" + DataStore.selectedGroup) as GroupFragment?
        } catch (e: Exception) {
            Logs.e(e)
            null
        }
    }

    fun switchAllGroupFragmentsLayout() {
        adapter.groupFragments.values.forEach { fragment ->
            if (fragment.isAdded && fragment.view != null) {
                fragment.switchLayoutMode()
            }
        }
    }

    fun refreshAllGroupFragmentsCardStyle() {
        adapter.groupFragments.values.forEach { fragment ->
            if (fragment.isAdded && fragment.view != null) {
                fragment.adapter?.notifyDataSetChanged()
            }
        }
    }

    val updateSelectedCallback = object : ViewPager2.OnPageChangeCallback() {
        override fun onPageScrolled(
            position: Int, positionOffset: Float, positionOffsetPixels: Int
        ) {
            if (adapter.groupList.size > position) {
                DataStore.selectedGroup = adapter.groupList[position].id
            }
        }
    }

    // ZyBox: 编辑页返回后恢复搜索状态（SearchView 失焦会被收起并清空，需在 onResume 重放）
    var savedSearchQuery = ""

    override fun onQueryTextChange(query: String): Boolean {
        savedSearchQuery = query
        getCurrentGroupFragment()?.adapter?.filter(query)
        return false
    }

    override fun onQueryTextSubmit(query: String): Boolean = false

    override fun onResume() {
        super.onResume()
        // ZyBox: 从分组管理页/其他页返回时立即刷新分组栏（新导入的订阅/分组马上出现，保持当前选中分组不变）
        if (!select && ::adapter.isInitialized) adapter.reload(true)
        // ZyBox: 从编辑页等返回时重放搜索关键字（SearchView 失焦收起会把搜索清空）
        if (savedSearchQuery.isNotEmpty()) {
            toolbar.findViewById<SearchView>(R.id.action_search)?.let { sv ->
                sv.setQuery(savedSearchQuery, false)
            }
        }
    }

    @SuppressLint("DetachAndAttachSameFragment")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (savedInstanceState != null) {
            parentFragmentManager.beginTransaction()
                .setReorderingAllowed(false)
                .detach(this)
                .attach(this)
                .commit()
        }
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        if (!select) {
            // ZyBox: 首页左上角不显示标题（删除 ZyBox 标题）
            toolbar.setTitle("")
            toolbar.inflateMenu(R.menu.add_profile_menu)
            toolbar.setOnMenuItemClickListener(this)
            // ZyBox 6.0: 加号 / 三个点改为自定义两列弹窗（直接给item绑监听，确保拦截子菜单展开）
            toolbar.menu.findItem(R.id.action_add)?.setOnMenuItemClickListener { showAddSheet(); true }
            toolbar.menu.findItem(R.id.action_misc)?.setOnMenuItemClickListener { showMoreSheet(); true }
            // ZyBox: 菜单开关项初始勾选状态
            toolbar.menu.findItem(R.id.action_toggle_auto_test)?.isChecked = DataStore.autoTestOnConnect
            toolbar.menu.findItem(R.id.action_toggle_sync_ping)?.isChecked = DataStore.syncPingOnTest
            toolbar.menu.findItem(R.id.action_toggle_sync_ping_fail)?.isChecked = DataStore.syncPingFailed
            toolbar.menu.findItem(R.id.action_global_mode)?.isChecked = DataStore.globalMode
            toolbar.menu.findItem(R.id.action_auto_test_delay)?.setTitle(
                getString(R.string.auto_test_delay_format, DataStore.autoTestDelay)
            )
            toolbar.menu.findItem(R.id.action_auto_test_retry)?.isChecked = DataStore.autoTestRetry
        } else {
            toolbar.setTitle(titleRes)
            toolbar.setNavigationIcon(R.drawable.ic_navigation_close)
            toolbar.setNavigationOnClickListener {
                requireActivity().finish()
            }
        }

        val searchView = toolbar.findViewById<SearchView>(R.id.action_search)
        if (searchView != null) {
            searchView.setOnQueryTextListener(this)
            searchView.maxWidth = Int.MAX_VALUE

            searchView.setOnQueryTextFocusChangeListener { _, hasFocus ->
                if (!hasFocus) {
                    // ZyBox: 失焦只清焦点，保留搜索框展开与过滤状态
                    searchView.clearFocus()
                }
            }
        }

        groupPager = view.findViewById(R.id.group_pager)
        tabLayout = view.findViewById(R.id.group_tab)
        adapter = GroupPagerAdapter()
        ProfileManager.addListener(adapter)
        GroupManager.addListener(adapter)

        groupPager.adapter = adapter
        groupPager.offscreenPageLimit = 2

        TabLayoutMediator(tabLayout, groupPager) { tab, position ->
            if (adapter.groupList.size > position) {
                tab.text = adapter.groupList[position].displayName()
            }
            tab.view.setOnLongClickListener { // clear toast
                true
            }
        }.attach()

        toolbar.setOnClickListener {
            val fragment = getCurrentGroupFragment()

            if (fragment != null) {
                val selectedProxy = selectedItem?.id ?: DataStore.selectedProxy
                val selectedProfileIndex =
                    fragment.adapter!!.configurationIdList.indexOf(selectedProxy)
                if (selectedProfileIndex != -1) {
                    val layoutManager = fragment.layoutManager
                    val first = layoutManager.findFirstVisibleItemPosition()
                    val last = layoutManager.findLastVisibleItemPosition()

                    if (selectedProfileIndex !in first..last) {
                        fragment.configurationListView.scrollTo(selectedProfileIndex, true)
                        return@setOnClickListener
                    }

                }

                fragment.configurationListView.scrollTo(0)
            }

        }

        DataStore.profileCacheStore.registerChangeListener(this)
    }

    override fun onPreferenceDataStoreChanged(store: PreferenceDataStore, key: String) {
        runOnMainDispatcher {
            // editingGroup
            if (key == Key.PROFILE_GROUP) {
                val targetId = DataStore.editingGroup
                if (targetId > 0 && targetId != DataStore.selectedGroup) {
                    DataStore.selectedGroup = targetId
                    val targetIndex = adapter.groupList.indexOfFirst { it.id == targetId }
                    if (targetIndex >= 0) {
                        groupPager.setCurrentItem(targetIndex, false)
                    } else {
                        adapter.reload()
                    }
                }
            }
        }
    }

    override fun onDestroy() {
        DataStore.profileCacheStore.unregisterChangeListener(this)

        if (::adapter.isInitialized) {
            GroupManager.removeListener(adapter)
            ProfileManager.removeListener(adapter)
        }

        super.onDestroy()
    }

    override fun onKeyDown(ketCode: Int, event: KeyEvent): Boolean {
        val fragment = getCurrentGroupFragment()
        fragment?.configurationListView?.apply {
            if (!hasFocus()) requestFocus()
        }
        return super.onKeyDown(ketCode, event)
    }

    // ZyBox: 多选导出到文件（标准 / +ping）
    private val multiExportFileStandard =
        registerForActivityResult(ActivityResultContracts.CreateDocument()) { uri ->
            if (uri != null) {
                val text = selectedProfiles().joinToString("\n") { multiLink(it, withPing = false, sn = false) }
                runOnDefaultDispatcher {
                    try {
                        requireContext().contentResolver.openOutputStream(uri)?.use { out ->
                            out.write(text.toByteArray())
                        }
                        onMainDispatcher {
                            (activity as MainActivity).snackbar(R.string.action_export_msg).show()
                        }
                    } catch (e: Exception) {
                        Logs.w(e)
                        onMainDispatcher {
                            (activity as MainActivity).snackbar(R.string.action_export_err).show()
                        }
                    }
                }
            }
        }

    private val multiExportFilePing =
        registerForActivityResult(ActivityResultContracts.CreateDocument()) { uri ->
            if (uri != null) {
                val text = selectedProfiles().joinToString("\n") { multiLink(it, withPing = true, sn = false) }
                runOnDefaultDispatcher {
                    try {
                        requireContext().contentResolver.openOutputStream(uri)?.use { out ->
                            out.write(text.toByteArray())
                        }
                        onMainDispatcher {
                            (activity as MainActivity).snackbar(R.string.action_export_msg).show()
                        }
                    } catch (e: Exception) {
                        Logs.w(e)
                        onMainDispatcher {
                            (activity as MainActivity).snackbar(R.string.action_export_err).show()
                        }
                    }
                }
            }
        }

    // ZyBox: 本次文件导入是否恢复 |ping= 标记（仅"从文件导入+ping"为 true）
    private var importRestorePing = false
    // ZyBox: 本次文件导入是否导入到新建分组（"从文件导入到新建分组/从文件导入+ping到新建分组"）
    private var importNewGroup = false

    private val importFile =
        registerForActivityResult(ActivityResultContracts.GetContent()) { file ->
            if (file != null) runOnDefaultDispatcher {
                // ZyBox: 文件"到新建分组"标志——try 外声明，供 catch 订阅导入时使用
                var wasNewGroup = false
                try {
                    val fileName =
                        requireContext().contentResolver.query(file, null, null, null, null)
                            ?.use { cursor ->
                                cursor.moveToFirst()
                                cursor.getColumnIndexOrThrow(OpenableColumns.DISPLAY_NAME)
                                    .let(cursor::getString)
                            }
                    val proxies = mutableListOf<AbstractBean>()
                    if (fileName != null && fileName.endsWith(".zip")) {
                        // try parse wireguard zip
                        val zip =
                            ZipInputStream(requireContext().contentResolver.openInputStream(file)!!)
                        while (true) {
                            val entry = zip.nextEntry ?: break
                            if (entry.isDirectory) continue
                            val fileText = zip.bufferedReader().readText()
                            RawUpdater.parseRaw(fileText, entry.name)
                                ?.let { pl -> proxies.addAll(pl) }
                            zip.closeEntry()
                        }
                        zip.closeQuietly()
                    } else {
                        val fileText =
                            requireContext().contentResolver.openInputStream(file)!!.use {
                                it.bufferedReader().readText()
                            }
                        RawUpdater.parseRaw(fileText, fileName ?: "")
                            ?.let { pl -> proxies.addAll(pl) }
                    }
                    if (proxies.isEmpty()) onMainDispatcher {
                        snackbar(getString(R.string.no_proxies_found_in_file)).show()
                    } else {
                        // ZyBox: 到新建分组：先创建新分组并切换到它
                        wasNewGroup = importNewGroup
                        if (importNewGroup) {
                            importNewGroup = false
                            createNewGroupForImport()
                        }
                        // ZyBox: 普通"从文件导入"不带 ping，只有"从文件导入+ping"恢复延迟标记
                        if (!importRestorePing) proxies.forEach { it.ping = 0; it.importedPing = false }
                        import(proxies)
                    }
                } catch (e: SubscriptionFoundException) {
                    // ZyBox: 文件"到新建分组"导入订阅时也强制新建分组
                    (requireActivity() as MainActivity).importSubscription(e.link.toUri(), wasNewGroup)
                } catch (e: Exception) {
                    Logs.w(e)
                    onMainDispatcher {
                        snackbar(e.readableMessage).show()
                    }
                }
            }
        }

    // ZyBox: 创建"到新建分组"用的默认基础分组"宇神神了"并切换到它（GroupManager.createGroup 会自动刷新分组栏）
    suspend fun createNewGroupForImport(): Long {
        val g = ProxyGroup(type = GroupType.BASIC).apply { name = "宇神神了" }
        val created = GroupManager.createGroup(g)
        DataStore.selectedGroup = created.id
        GroupManager.postReload(created.id)
        return created.id
    }

    suspend fun import(proxies: List<AbstractBean>) {
        val targetId = DataStore.selectedGroupForImport()
        var order = SagerDatabase.proxyDao.nextOrder(targetId) ?: 1L
        val entities = ArrayList<ProxyEntity>(proxies.size)
        for (proxy in proxies) {
            proxy.applyDefaultValues()
            entities.add(ProxyEntity(groupId = targetId).apply {
                putBean(proxy)
                userOrder = order++
            })
        }
        // 单事务批量插入，避免大文件导入时逐条事务导致的锁竞争/中途失败
        SagerDatabase.proxyDao.insert(entities)
        // ZyBox: 导入后同步迁移"未分组"节点到默认导入分组"宇神神了"并删除未分组。
        // 在数据层完成而非依赖刷新时处理，确保导入完成瞬间任何刷新都不会再出现未分组。
        SagerDatabase.groupDao.allGroups().let { groups ->
            val ungrouped = groups.find { it.ungrouped }
            val zyGroup = groups.find { it.name == "宇神神了" && !it.ungrouped }
            if (ungrouped != null && zyGroup != null && ungrouped.id != zyGroup.id) {
                val old = SagerDatabase.proxyDao.getByGroup(ungrouped.id)
                if (old.isNotEmpty()) {
                    var order = SagerDatabase.proxyDao.nextOrder(zyGroup.id) ?: 1L
                    old.forEach {
                        it.groupId = zyGroup.id
                        it.userOrder = order++
                    }
                    SagerDatabase.proxyDao.updateProxy(old)
                }
                SagerDatabase.groupDao.deleteGroup(ungrouped)
            }
        }
        onMainDispatcher {
            DataStore.editingGroup = targetId
            // ZyBox: 导入后立即刷新分组栏（新增分组马上出现），保持当前选中分组不变
            if (::adapter.isInitialized) {
                adapter.reload(true)
                // 目标分组的页面已存在时同步刷新节点列表，无需重进软件/切分组
                adapter.groupFragments[targetId]?.adapter?.reloadProfiles()
                // ZyBox: 双保险——reload 的 UI 更新偶尔滞后，post 一次兜底确保未分组立即消失
                view?.post {
                    if (::adapter.isInitialized) adapter.reload(true)
                }
            }
            snackbar(
                requireContext().resources.getQuantityString(
                    R.plurals.added, proxies.size, proxies.size
                )
            ).show()
        }

    }

    // ===== ZyBox 6.1: 操作弹窗（加号导入 / 三个点菜单）=====
    /** kind: action=直接按钮(点完关闭) / check=开关(复选框,点完不关) / group=一级分组(点开二级) */
    data class SheetItem(
        val id: Int,
        val label: String,
        val checked: Boolean = false,
        val kind: String = "action",
        val children: List<SheetItem> = emptyList()
    )

    /** 把差异词 ping / 新建 / 当前 染成醒目粉色 */
    private fun colorizeSheetLabel(ctx: android.content.Context, text: String): android.text.SpannableStringBuilder {
        val ssb = android.text.SpannableStringBuilder(text)
        val rules = arrayOf(
            "ping" to io.nekohasekai.sagernet.R.color.zybox_pink_ping,
            "新建" to io.nekohasekai.sagernet.R.color.zybox_pink_new,
            "当前" to io.nekohasekai.sagernet.R.color.zybox_pink_current
        )
        for ((kw, colorRes) in rules) {
            var from = 0
            while (true) {
                val at = text.indexOf(kw, from)
                if (at < 0) break
                ssb.setSpan(
                    ForegroundColorSpan(androidx.core.content.ContextCompat.getColor(ctx, colorRes)),
                    at, at + kw.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                )
                ssb.setSpan(
                    android.text.style.StyleSpan(android.graphics.Typeface.BOLD),
                    at, at + kw.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                )
                from = at + kw.length
            }
        }
        return ssb
    }

    /**
     * 统一分发菜单动作：先在本 toolbar 与所有分组 toolbar 上找 menuItem 并 invoke()，
     * 命中各自绑定的 setOnMenuItemClickListener（排序/布局/卡片等）；未命中再走 fragment.onMenuItemClick。
     */
    private fun dispatchMenuItem(id: Int): Boolean {
        val menus = ArrayList<android.view.Menu>()
        toolbar.menu?.let { menus.add(it) }
        try {
            for (gf in adapter.groupFragments.values) {
                if (gf.isAdded) {
                    val gt = gf.requireView().findViewById<androidx.appcompat.widget.Toolbar>(R.id.toolbar)
                    menus.add(gt.menu)
                }
            }
        } catch (_: Exception) {}
        for (menu in menus) {
            val mi = menu.findItem(id) ?: continue
            val handled = (mi as? androidx.appcompat.view.menu.MenuItemImpl)?.invoke() ?: false
            if (handled) return true
        }
        val own = toolbar.menu.findItem(id)
        return if (own != null) onMenuItemClick(own) else false
    }

    /** 通用两列按钮弹窗（加号导入用）：标题 + 关闭叉 + 分组两列按钮，无副标签 */
    private fun showActionSheet(titleText: String, groups: List<Pair<String, List<SheetItem>>>) {
        val ctx = requireContext()
        val view = LayoutInflater.from(ctx).inflate(R.layout.dialog_action_sheet, null)
        view.findViewById<TextView>(R.id.sheet_title).text = titleText
        view.findViewById<View>(R.id.sheet_back).visibility = View.GONE
        val container = view.findViewById<LinearLayout>(R.id.sheet_container)
        val dialog = MaterialAlertDialogBuilder(ctx).setView(view).create()
        view.findViewById<View>(R.id.sheet_close).setOnClickListener { dialog.dismiss() }

        groups.forEach { (groupName, items) ->
            if (groupName.isNotEmpty()) {
                val head = TextView(ctx).apply {
                    text = groupName
                    textSize = 13f
                    setTextColor(androidx.core.content.ContextCompat.getColor(
                        ctx, io.nekohasekai.sagernet.R.color.zybox_pink_current))
                    setTypeface(null, android.graphics.Typeface.BOLD)
                    setPadding(4, 14, 4, 6)
                }
                container.addView(head)
            }
            var row: LinearLayout? = null
            items.forEachIndexed { idx, act ->
                if (idx % 2 == 0) {
                    row = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
                    container.addView(row)
                }
                val btn = LayoutInflater.from(ctx).inflate(R.layout.sheet_action_button, row, false)
                val label = btn.findViewById<TextView>(R.id.sheet_btn_label)
                label.text = colorizeSheetLabel(ctx, act.label)
                btn.setOnClickListener {
                    dialog.dismiss()
                    dispatchMenuItem(act.id)
                }
                val lp = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                lp.setMargins(4, 4, 4, 4)
                row!!.addView(btn, lp)
            }
        }
        dialog.show()
    }

    /** 加号：导入方式(一级) → 各自二级(+ping/当前/新建)，差异词在标题内染粉 */
    private fun showAddSheet() {
        fun si(id: Int, label: String) = SheetItem(id, label)
        showActionSheet(getString(R.string.add_profile), listOf(
            "从剪切板导入" to listOf(
                si(R.id.action_import_clipboard, "导入到当前分组"),
                si(R.id.action_import_clipboard_ping, "+ping 导入到当前分组"),
                si(R.id.action_import_clipboard_new_group, "导入到新建分组"),
                si(R.id.action_import_clipboard_ping_new_group, "+ping 导入到新建分组")
            ),
            "从文件导入" to listOf(
                si(R.id.action_import_file, "导入到当前分组"),
                si(R.id.action_import_file_ping, "+ping 导入到当前分组"),
                si(R.id.action_import_file_new_group, "导入到新建分组"),
                si(R.id.action_import_file_ping_new_group, "+ping 导入到新建分组")
            ),
            "扫描二维码" to listOf(
                si(R.id.action_scan_qr_code, "扫码导入到当前分组"),
                si(R.id.action_scan_qr_new_group, "扫码导入到新建分组")
            ),
            "手动创建节点 · 当前分组" to listOf(
                si(R.id.action_new_socks, "SOCKS"), si(R.id.action_new_http, "HTTP"),
                si(R.id.action_new_ss, "Shadowsocks"), si(R.id.action_new_vmess, "VMess"),
                si(R.id.action_new_vless, "VLESS"), si(R.id.action_new_trojan, "Trojan"),
                si(R.id.action_new_hysteria, "Hysteria"), si(R.id.action_new_tuic, "TUIC"),
                si(R.id.action_new_ssh, "SSH"), si(R.id.action_new_wg, "WireGuard")
            ),
            "手动创建节点 · 新建分组" to listOf(
                si(R.id.action_new_socks_new_group, "SOCKS"), si(R.id.action_new_http_new_group, "HTTP"),
                si(R.id.action_new_ss_new_group, "Shadowsocks"), si(R.id.action_new_vmess_new_group, "VMess"),
                si(R.id.action_new_vless_new_group, "VLESS"), si(R.id.action_new_trojan_new_group, "Trojan"),
                si(R.id.action_new_hysteria_new_group, "Hysteria"), si(R.id.action_new_tuic_new_group, "TUIC"),
                si(R.id.action_new_ssh_new_group, "SSH"), si(R.id.action_new_wg_new_group, "WireGuard")
            )
        ))
    }

    /**
     * 三个点：一级 = 连接自动测速(展开二级) / 排序与外观(展开二级) / 若干直接项与开关
     * 开关用复选框且点击不关闭弹窗；直接按钮点击关闭；二级点开后带返回箭头
     */
    private fun showMoreSheet() {
        val ctx = requireContext()
        val view = LayoutInflater.from(ctx).inflate(R.layout.dialog_action_sheet, null)
        val titleView = view.findViewById<TextView>(R.id.sheet_title)
        val backView = view.findViewById<View>(R.id.sheet_back)
        val container = view.findViewById<LinearLayout>(R.id.sheet_container)
        val dialog = MaterialAlertDialogBuilder(ctx).setView(view).create()
        view.findViewById<View>(R.id.sheet_close).setOnClickListener { dialog.dismiss() }

        fun act(id: Int, label: String) = SheetItem(id, label, kind = "action")
        fun chk(id: Int, label: String, on: Boolean) = SheetItem(id, label, checked = on, kind = "check")

        val autoTestGroup = SheetItem(-1, getString(R.string.toggle_auto_test), kind = "group", children = listOf(
            chk(R.id.action_toggle_auto_test, getString(R.string.toggle_auto_test), DataStore.autoTestOnConnect),
            act(R.id.action_auto_test_delay, getString(R.string.auto_test_delay_format, DataStore.autoTestDelay)),
            chk(R.id.action_auto_test_retry, getString(R.string.auto_test_retry), DataStore.autoTestRetry)
        ))
        val sortGroup = SheetItem(-2, getString(R.string.sort_and_layout), kind = "group", children = listOf(
            act(R.id.action_order_origin, getString(R.string.group_order_origin)),
            act(R.id.action_order_by_name, getString(R.string.group_order_by_name)),
            act(R.id.action_order_by_delay, getString(R.string.group_order_by_delay)),
            act(R.id.action_layout_single, getString(R.string.layout_single_column)),
            act(R.id.action_layout_double, getString(R.string.layout_double_column)),
            act(R.id.action_card_style_classic, getString(R.string.card_style_classic)),
            act(R.id.action_card_style_stroke, getString(R.string.card_style_stroke))
        ))
        val topLevel = listOf(
            autoTestGroup,
            sortGroup,
            chk(R.id.action_toggle_sync_ping, getString(R.string.toggle_sync_ping), DataStore.syncPingOnTest),
            chk(R.id.action_toggle_sync_ping_fail, getString(R.string.toggle_sync_ping_fail), DataStore.syncPingFailed),
            chk(R.id.action_global_mode, getString(R.string.global_mode), DataStore.globalMode),
            act(R.id.action_update_subscription, getString(R.string.update_current_subscription)),
            act(R.id.action_clear_traffic_statistics, getString(R.string.clear_traffic_statistics)),
            act(R.id.action_remove_duplicate, getString(R.string.remove_duplicate)),
            act(R.id.action_remove_duplicate_strict, getString(R.string.remove_duplicate_strict)),
            act(R.id.action_connection_tcp_ping, getString(R.string.connection_test_tcp_ping)),
            act(R.id.action_connection_url_test, getString(R.string.connection_test_url_test)),
            act(R.id.action_connection_tcp_ping_untested, getString(R.string.connection_tcp_ping_untested)),
            act(R.id.action_connection_url_test_untested, getString(R.string.connection_url_test_untested)),
            act(R.id.action_connection_test_clear_results, getString(R.string.connection_test_clear_results)),
            act(R.id.action_connection_test_delete_unavailable, getString(R.string.connection_test_delete_unavailable))
        )

        fun render(entries: List<SheetItem>, levelTitle: String, isSub: Boolean) {
            container.removeAllViews()
            titleView.text = levelTitle
            backView.visibility = if (isSub) View.VISIBLE else View.GONE
            backView.setOnClickListener { render(topLevel, getString(R.string.sort_and_layout), false) }

            entries.forEach { e ->
                when (e.kind) {
                    "group" -> {
                        val row = LayoutInflater.from(ctx).inflate(R.layout.sheet_action_button, container, false)
                        row.findViewById<TextView>(R.id.sheet_btn_label).text = e.label
                        // 右侧三个点表示可展开
                        val more = TextView(ctx).apply {
                            text = "⋯"
                            textSize = 20f
                            setTextColor(androidx.core.content.ContextCompat.getColor(
                                ctx, io.nekohasekai.sagernet.R.color.zybox_pink_current))
                            setPadding(12, 0, 0, 0)
                        }
                        (row as LinearLayout).addView(more)
                        row.setOnClickListener { render(e.children, e.label, true) }
                        container.addView(row, LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
                        ).apply { setMargins(4, 4, 4, 4) })
                    }
                    "check" -> {
                        val row = LayoutInflater.from(ctx).inflate(R.layout.sheet_check_button, container, false)
                        row.findViewById<TextView>(R.id.sheet_check_label).text = e.label
                        val box = row.findViewById<com.google.android.material.checkbox.MaterialCheckBox>(R.id.sheet_check_box)
                        box.isChecked = e.checked
                        row.setOnClickListener {
                            dispatchMenuItem(e.id)
                            // 不关闭弹窗，重绘刷新勾选态
                            val fresh = entries.map { src ->
                                val on = when (src.id) {
                                    R.id.action_toggle_auto_test -> DataStore.autoTestOnConnect
                                    R.id.action_auto_test_retry -> DataStore.autoTestRetry
                                    R.id.action_toggle_sync_ping -> DataStore.syncPingOnTest
                                    R.id.action_toggle_sync_ping_fail -> DataStore.syncPingFailed
                                    R.id.action_global_mode -> DataStore.globalMode
                                    else -> src.checked
                                }
                                src.copy(checked = on)
                            }
                            render(fresh, levelTitle, isSub)
                        }
                        container.addView(row, LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
                        ).apply { setMargins(4, 4, 4, 4) })
                    }
                    else -> {
                        val row = LayoutInflater.from(ctx).inflate(R.layout.sheet_action_button, container, false)
                        row.findViewById<TextView>(R.id.sheet_btn_label).text = e.label
                        row.setOnClickListener {
                            dialog.dismiss()
                            dispatchMenuItem(e.id)
                        }
                        container.addView(row, LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
                        ).apply { setMargins(4, 4, 4, 4) })
                    }
                }
            }
        }

        render(topLevel, getString(R.string.sort_and_layout), false)
        dialog.show()
    }

    override fun onMenuItemClick(item: MenuItem): Boolean {
        when (item.itemId) {
            // ZyBox 6.0: 拦截加号/三个点，弹自定义两列弹窗（阻止系统 PopupMenu）
            R.id.action_add -> { showAddSheet(); return true }
            R.id.action_misc -> { showMoreSheet(); return true }
            // ===== ZyBox: 多选模式 =====
            R.id.action_multi_select -> {
                enterMultiSelect()
            }
            // ZyBox: 区间选择按钮——进入区间模式(变"取消")/退出区间模式(恢复普通多选点击)
            R.id.action_multi_range -> {
                multiRangeMode = !multiRangeMode
                multiRangeAnchor = null
                val item2 = toolbar.menu.findItem(R.id.action_multi_range)
                if (multiRangeMode) {
                    item2?.setTitle(R.string.multi_range_cancel)
                    snackbar(getString(R.string.multi_range_tip)).show()
                } else {
                    item2?.setTitle(R.string.multi_range_btn)
                }
                adapter.groupFragments[DataStore.selectedGroup]?.adapter?.notifyDataSetChanged()
                true
            }

            R.id.action_multi_select_all -> {
                multiSelectedIds.clear()
                multiSelectedIds.addAll(currentGroupProfiles().map { it.id })
                adapter.groupFragments[DataStore.selectedGroup]?.adapter?.notifyDataSetChanged()
            }
            R.id.action_multi_select_invert -> {
                val all = currentGroupProfiles().map { it.id }.toSet()
                val keep = all - multiSelectedIds
                multiSelectedIds.clear()
                multiSelectedIds.addAll(keep)
                adapter.groupFragments[DataStore.selectedGroup]?.adapter?.notifyDataSetChanged()
            }
            R.id.action_multi_select_exit -> {
                exitMultiSelect()
            }
            R.id.action_multi_clear_traffic -> {
                multiClearTraffic()
            }
            R.id.action_multi_delete -> {
                runOnDefaultDispatcher {
                    val toDelete = selectedProfiles()
                    confirmMultiDelete(toDelete, getString(R.string.delete_confirm_prompt))
                }
            }
            R.id.action_multi_remove_duplicate -> {
                multiRemoveDuplicate(strict = false)
            }
            R.id.action_multi_remove_duplicate_strict -> {
                multiRemoveDuplicate(strict = true)
            }
            R.id.action_multi_tcp_ping -> {
                pingTest(false, multiSelectedIds.toSet())
            }
            R.id.action_multi_url_test -> {
                urlTest(multiSelectedIds.toSet())
            }
            R.id.action_multi_clear_results -> {
                multiClearResults()
            }
            R.id.action_multi_delete_unavailable -> {
                multiDeleteUnavailable()
            }
            R.id.action_multi_qr_standard -> multiQr(withPing = false, sn = false)
            R.id.action_multi_qr_standard_ping -> multiQr(withPing = true, sn = false)
            R.id.action_multi_qr_sn -> multiQr(withPing = false, sn = true)
            R.id.action_multi_clipboard_standard -> multiClipboard(withPing = false, sn = false)
            R.id.action_multi_clipboard_standard_ping -> multiClipboard(withPing = true, sn = false)
            R.id.action_multi_clipboard_sn -> multiClipboard(withPing = false, sn = true)
            // ZyBox: 多选导出到文件
            R.id.action_multi_file_standard -> {
                val n = multiSelectedIds.size
                if (n == 0) {
                    snackbar(getString(R.string.action_export_err)).show()
                } else multiExportFileStandard.launch("zybox_multi_standard.txt")
            }
            R.id.action_multi_file_ping -> {
                val n = multiSelectedIds.size
                if (n == 0) {
                    snackbar(getString(R.string.action_export_err)).show()
                } else multiExportFilePing.launch("zybox_multi_ping.txt")
            }
            // ZyBox: 回到顶部
            R.id.action_scroll_top -> {
                adapter.groupFragments[DataStore.selectedGroup]
                    ?.configurationListView?.scrollToPosition(0)
                snackbar(getString(R.string.action_scroll_top_done)).show()
            }

            // ZyBox: 刷新当前分组列表（重读数据库并按当前排序重新排序，测速后点一下立即生效）
            R.id.action_refresh -> {
                runOnDefaultDispatcher {
                    GroupManager.postReload(DataStore.currentGroupId())
                }
                snackbar(getString(R.string.action_refresh_done)).show()
            }

            R.id.action_scan_qr_code -> {
                startActivity(Intent(context, ScannerActivity::class.java))
            }

            R.id.action_import_clipboard -> {
                val text = SagerNet.getClipboardText()
                if (text.isBlank()) {
                    snackbar(getString(R.string.clipboard_empty)).show()
                } else runOnDefaultDispatcher {
                    try {
                        val proxies = RawUpdater.parseRaw(text)
                        if (proxies.isNullOrEmpty()) onMainDispatcher {
                            snackbar(getString(R.string.no_proxies_found_in_clipboard)).show()
                        } else {
                            // ZyBox: 普通导入不带 ping
                            proxies.forEach { it.ping = 0; it.importedPing = false }
                            import(proxies)
                        }
                    } catch (e: SubscriptionFoundException) {
                        (requireActivity() as MainActivity).importSubscription(e.link.toUri())
                    } catch (e: Exception) {
                        Logs.w(e)

                        onMainDispatcher {
                            snackbar(e.readableMessage).show()
                        }
                    }
                }
            }

            R.id.action_import_file -> {
                importRestorePing = false
                startFilesForResult(importFile, "*/*")
            }

            // ZyBox: 从剪切板导入+ping（恢复 |ping= 标记，含超时/不可用/连接重置的失败状态）
            R.id.action_import_clipboard_ping -> {
                val text = SagerNet.getClipboardText()
                if (text.isBlank()) {
                    snackbar(getString(R.string.clipboard_empty)).show()
                } else runOnDefaultDispatcher {
                    try {
                        val proxies = RawUpdater.parseRaw(text)
                        if (proxies.isNullOrEmpty()) onMainDispatcher {
                            snackbar(getString(R.string.no_proxies_found_in_clipboard)).show()
                        } else import(proxies)
                    } catch (e: SubscriptionFoundException) {
                        (requireActivity() as MainActivity).importSubscription(e.link.toUri())
                    } catch (e: Exception) {
                        Logs.w(e)
                        onMainDispatcher {
                            snackbar(e.readableMessage).show()
                        }
                    }
                }
            }

            // ZyBox: 从文件导入+ping（恢复 |ping= 标记，含失败状态）
            R.id.action_import_file_ping -> {
                importRestorePing = true
                startFilesForResult(importFile, "*/*")
            }

            // ZyBox: 从剪切板导入到新建分组
            R.id.action_import_clipboard_new_group -> {
                val text = SagerNet.getClipboardText()
                if (text.isBlank()) {
                    snackbar(getString(R.string.clipboard_empty)).show()
                } else runOnDefaultDispatcher {
                    try {
                        val proxies = RawUpdater.parseRaw(text)
                        if (proxies.isNullOrEmpty()) onMainDispatcher {
                            snackbar(getString(R.string.no_proxies_found_in_clipboard)).show()
                        } else {
                            createNewGroupForImport()
                            proxies.forEach { it.ping = 0; it.importedPing = false }
                            import(proxies)
                        }
                    } catch (e: SubscriptionFoundException) {
                        // ZyBox: 剪切板"到新建分组"导入订阅时强制新建分组
                        (requireActivity() as MainActivity).importSubscription(e.link.toUri(), true)
                    } catch (e: Exception) {
                        Logs.w(e)
                        onMainDispatcher {
                            snackbar(e.readableMessage).show()
                        }
                    }
                }
            }

            // ZyBox: 从文件导入到新建分组
            R.id.action_import_file_new_group -> {
                importNewGroup = true
                importRestorePing = false
                startFilesForResult(importFile, "*/*")
            }

            // ZyBox: 从剪切板导入+ping到新建分组
            R.id.action_import_clipboard_ping_new_group -> {
                val text = SagerNet.getClipboardText()
                if (text.isBlank()) {
                    snackbar(getString(R.string.clipboard_empty)).show()
                } else runOnDefaultDispatcher {
                    try {
                        val proxies = RawUpdater.parseRaw(text)
                        if (proxies.isNullOrEmpty()) onMainDispatcher {
                            snackbar(getString(R.string.no_proxies_found_in_clipboard)).show()
                        } else {
                            createNewGroupForImport()
                            import(proxies)
                        }
                    } catch (e: SubscriptionFoundException) {
                        // ZyBox: 剪切板+ping"到新建分组"导入订阅时强制新建分组
                        (requireActivity() as MainActivity).importSubscription(e.link.toUri(), true)
                    } catch (e: Exception) {
                        Logs.w(e)
                        onMainDispatcher {
                            snackbar(e.readableMessage).show()
                        }
                    }
                }
            }

            // ZyBox: 从文件导入+ping到新建分组
            R.id.action_import_file_ping_new_group -> {
                importNewGroup = true
                importRestorePing = true
                startFilesForResult(importFile, "*/*")
            }

            // ZyBox: 扫描二维码到新建分组
            R.id.action_scan_qr_new_group -> {
                runOnDefaultDispatcher {
                    createNewGroupForImport()
                    onMainDispatcher {
                        startActivity(Intent(context, ScannerActivity::class.java))
                    }
                }
            }

            R.id.action_new_socks -> {
                startActivity(Intent(requireActivity(), SocksSettingsActivity::class.java))
            }

            R.id.action_new_http -> {
                startActivity(Intent(requireActivity(), HttpSettingsActivity::class.java))
            }

            R.id.action_new_ss -> {
                startActivity(Intent(requireActivity(), ShadowsocksSettingsActivity::class.java))
            }

            R.id.action_new_vmess -> {
                startActivity(Intent(requireActivity(), VMessSettingsActivity::class.java))
            }

            R.id.action_new_vless -> {
                startActivity(Intent(requireActivity(), VMessSettingsActivity::class.java).apply {
                    putExtra("vless", true)
                })
            }

            R.id.action_new_trojan -> {
                startActivity(Intent(requireActivity(), TrojanSettingsActivity::class.java))
            }

            R.id.action_new_trojan_go -> {
                startActivity(Intent(requireActivity(), TrojanGoSettingsActivity::class.java))
            }

            R.id.action_new_mieru -> {
                startActivity(Intent(requireActivity(), MieruSettingsActivity::class.java))
            }

            R.id.action_new_naive -> {
                startActivity(Intent(requireActivity(), NaiveSettingsActivity::class.java))
            }

            R.id.action_new_hysteria -> {
                startActivity(Intent(requireActivity(), HysteriaSettingsActivity::class.java))
            }

            R.id.action_new_tuic -> {
                startActivity(Intent(requireActivity(), TuicSettingsActivity::class.java))
            }

            R.id.action_new_ssh -> {
                startActivity(Intent(requireActivity(), SSHSettingsActivity::class.java))
            }

            R.id.action_new_wg -> {
                startActivity(Intent(requireActivity(), WireGuardSettingsActivity::class.java))
            }

            R.id.action_new_shadowtls -> {
                startActivity(Intent(requireActivity(), ShadowTLSSettingsActivity::class.java))
            }

            R.id.action_new_anytls -> {
                startActivity(Intent(requireActivity(), AnyTLSSettingsActivity::class.java))
            }

            R.id.action_new_config -> {
                startActivity(Intent(requireActivity(), ConfigSettingActivity::class.java))
            }

            R.id.action_new_chain -> {
                startActivity(Intent(requireActivity(), ChainSettingsActivity::class.java))
            }

            // ZyBox: 手动输入到新建分组（先创建新分组再打开设置页，保存时自动落到新分组）
            R.id.action_new_socks_new_group -> {
                runOnDefaultDispatcher { createNewGroupForImport(); onMainDispatcher { startActivity(Intent(requireActivity(), SocksSettingsActivity::class.java)) } }
            }
            R.id.action_new_http_new_group -> {
                runOnDefaultDispatcher { createNewGroupForImport(); onMainDispatcher { startActivity(Intent(requireActivity(), HttpSettingsActivity::class.java)) } }
            }
            R.id.action_new_ss_new_group -> {
                runOnDefaultDispatcher { createNewGroupForImport(); onMainDispatcher { startActivity(Intent(requireActivity(), ShadowsocksSettingsActivity::class.java)) } }
            }
            R.id.action_new_vmess_new_group -> {
                runOnDefaultDispatcher { createNewGroupForImport(); onMainDispatcher { startActivity(Intent(requireActivity(), VMessSettingsActivity::class.java)) } }
            }
            R.id.action_new_vless_new_group -> {
                runOnDefaultDispatcher { createNewGroupForImport(); onMainDispatcher { startActivity(Intent(requireActivity(), VMessSettingsActivity::class.java).apply { putExtra("vless", true) }) } }
            }
            R.id.action_new_trojan_new_group -> {
                runOnDefaultDispatcher { createNewGroupForImport(); onMainDispatcher { startActivity(Intent(requireActivity(), TrojanSettingsActivity::class.java)) } }
            }
            R.id.action_new_trojan_go_new_group -> {
                runOnDefaultDispatcher { createNewGroupForImport(); onMainDispatcher { startActivity(Intent(requireActivity(), TrojanGoSettingsActivity::class.java)) } }
            }
            R.id.action_new_mieru_new_group -> {
                runOnDefaultDispatcher { createNewGroupForImport(); onMainDispatcher { startActivity(Intent(requireActivity(), MieruSettingsActivity::class.java)) } }
            }
            R.id.action_new_naive_new_group -> {
                runOnDefaultDispatcher { createNewGroupForImport(); onMainDispatcher { startActivity(Intent(requireActivity(), NaiveSettingsActivity::class.java)) } }
            }
            R.id.action_new_hysteria_new_group -> {
                runOnDefaultDispatcher { createNewGroupForImport(); onMainDispatcher { startActivity(Intent(requireActivity(), HysteriaSettingsActivity::class.java)) } }
            }
            R.id.action_new_tuic_new_group -> {
                runOnDefaultDispatcher { createNewGroupForImport(); onMainDispatcher { startActivity(Intent(requireActivity(), TuicSettingsActivity::class.java)) } }
            }
            R.id.action_new_ssh_new_group -> {
                runOnDefaultDispatcher { createNewGroupForImport(); onMainDispatcher { startActivity(Intent(requireActivity(), SSHSettingsActivity::class.java)) } }
            }
            R.id.action_new_wg_new_group -> {
                runOnDefaultDispatcher { createNewGroupForImport(); onMainDispatcher { startActivity(Intent(requireActivity(), WireGuardSettingsActivity::class.java)) } }
            }
            R.id.action_new_shadowtls_new_group -> {
                runOnDefaultDispatcher { createNewGroupForImport(); onMainDispatcher { startActivity(Intent(requireActivity(), ShadowTLSSettingsActivity::class.java)) } }
            }
            R.id.action_new_anytls_new_group -> {
                runOnDefaultDispatcher { createNewGroupForImport(); onMainDispatcher { startActivity(Intent(requireActivity(), AnyTLSSettingsActivity::class.java)) } }
            }
            R.id.action_new_config_new_group -> {
                runOnDefaultDispatcher { createNewGroupForImport(); onMainDispatcher { startActivity(Intent(requireActivity(), ConfigSettingActivity::class.java)) } }
            }
            R.id.action_new_chain_new_group -> {
                runOnDefaultDispatcher { createNewGroupForImport(); onMainDispatcher { startActivity(Intent(requireActivity(), ChainSettingsActivity::class.java)) } }
            }

            // ZyBox: 连接自动测速 开关（默认开，点击切换）
            R.id.action_toggle_auto_test -> {
                DataStore.autoTestOnConnect = !DataStore.autoTestOnConnect
                item.isChecked = DataStore.autoTestOnConnect
                true
            }

            // ZyBox: 自动测速等待时间（弹输入框修改，ms 只读展示、只改数字）
            R.id.action_auto_test_delay -> {
                val container = android.widget.LinearLayout(requireContext()).apply {
                    orientation = android.widget.LinearLayout.HORIZONTAL
                    gravity = android.view.Gravity.CENTER_VERTICAL
                    setPadding(48, 8, 48, 8)
                }
                val edit = androidx.appcompat.widget.AppCompatEditText(requireContext()).apply {
                    setText(DataStore.autoTestDelay.toString())
                    inputType = android.text.InputType.TYPE_CLASS_NUMBER
                    setSelectAllOnFocus(true)
                    layoutParams = android.widget.LinearLayout.LayoutParams(
                        0, android.view.ViewGroup.LayoutParams.WRAP_CONTENT, 1f
                    )
                }
                val unit = android.widget.TextView(requireContext()).apply {
                    text = "ms"
                    textSize = 16f
                    setTextColor(android.graphics.Color.parseColor("#9E9E9E"))
                    setPadding(8, 0, 0, 0)
                }
                container.addView(edit)
                container.addView(unit)
                MaterialAlertDialogBuilder(requireContext())
                    .setTitle(R.string.auto_test_delay_title)
                    .setMessage(R.string.auto_test_delay_tip)
                    .setView(container)
                    .setPositiveButton(R.string.yes) { _, _ ->
                        val v = edit.text.toString().trim().toIntOrNull()
                        if (v != null && v > 0) {
                            DataStore.autoTestDelay = v
                            toolbar.menu.findItem(R.id.action_auto_test_delay)?.setTitle(
                                getString(R.string.auto_test_delay_format, DataStore.autoTestDelay)
                            )
                        } else {
                            snackbar(getString(R.string.action_import_err)).show()
                        }
                    }
                    .setNegativeButton(android.R.string.cancel, null)
                    .show()
                true
            }

            // ZyBox: 首次失败重试 开关（默认开）
            R.id.action_auto_test_retry -> {
                DataStore.autoTestRetry = !DataStore.autoTestRetry
                item.isChecked = DataStore.autoTestRetry
                true
            }

            // ZyBox: 测速延迟持久化同步 开关（与"同↑+红色保留"单选互斥；取消则两者都关）
            R.id.action_toggle_sync_ping -> {
                DataStore.syncPingOnTest = !DataStore.syncPingOnTest
                if (!DataStore.syncPingOnTest) DataStore.syncPingFailed = false
                item.isChecked = DataStore.syncPingOnTest
                toolbar.menu.findItem(R.id.action_toggle_sync_ping_fail)?.isChecked =
                    DataStore.syncPingFailed
                true
            }

            // ZyBox: 同↑+红色保留——与"测速延迟持久化同步"单选互斥（勾选时自动带上基础同步）
            R.id.action_toggle_sync_ping_fail -> {
                DataStore.syncPingFailed = !DataStore.syncPingFailed
                if (DataStore.syncPingFailed) DataStore.syncPingOnTest = true
                item.isChecked = DataStore.syncPingFailed
                toolbar.menu.findItem(R.id.action_toggle_sync_ping)?.isChecked =
                    DataStore.syncPingOnTest
                true
            }

            // ZyBox: 全局模式（绕过路由规则，全部流量走当前节点）
            R.id.action_global_mode -> {
                item.isChecked = !item.isChecked
                DataStore.globalMode = item.isChecked
                if (DataStore.serviceState.canStop) {
                    runOnDefaultDispatcher {
                        try {
                            delay(500)
                            snackbar(getString(R.string.need_reload)).setAction(R.string.apply) {
                                runOnDefaultDispatcher {
                                    try {
                                        delay(100)
                                        SagerNet.reloadService()
                                    } catch (e: Exception) {
                                        Logs.w(e)
                                        onMainDispatcher {
                                            snackbar(getString(R.string.service_failed)).show()
                                        }
                                    }
                                }
                            }.show()
                        } catch (e: Exception) {
                            Logs.w(e)
                            onMainDispatcher {
                                snackbar(getString(R.string.service_failed)).show()
                            }
                        }
                    }
                }
                true
            }

            R.id.action_update_subscription -> {
                val group = DataStore.currentGroup()
                runOnLifecycleDispatcher {
                    val hasSubs = SagerDatabase.subscriptionDao.countByGroup(group.id) > 0
                    if (group.type != GroupType.SUBSCRIPTION && !hasSubs) {
                        onMainDispatcher {
                            snackbar(R.string.group_not_subscription).show()
                        }
                        Logs.e("onMenuItemClick: Group(${group.displayName()}) is not subscription")
                    } else {
                        if (group.type == GroupType.SUBSCRIPTION && group.subscription != null) {
                            GroupUpdater.startUpdate(group, true)
                        }
                        for (entity in SagerDatabase.subscriptionDao.getByGroup(group.id)) {
                            GroupUpdater.startUpdate(entity, true)
                        }
                    }
                }
            }

            R.id.action_clear_traffic_statistics -> {
                runOnDefaultDispatcher {
                    val profiles = SagerDatabase.proxyDao.getByGroup(DataStore.currentGroupId())
                    val toClear = mutableListOf<ProxyEntity>()
                    if (profiles.isNotEmpty()) for (profile in profiles) {
                        if (profile.tx != 0L || profile.rx != 0L) {
                            profile.tx = 0
                            profile.rx = 0
                            toClear.add(profile)
                        }
                    }
                    if (toClear.isNotEmpty()) {
                        ProfileManager.updateProfile(toClear)
                    }
                }
            }

            R.id.action_connection_test_clear_results -> {
                runOnDefaultDispatcher {
                    val profiles = SagerDatabase.proxyDao.getByGroup(DataStore.currentGroupId())
                    val toClear = mutableListOf<ProxyEntity>()
                    if (profiles.isNotEmpty()) for (profile in profiles) {
                        if (profile.status != 0) {
                            profile.status = 0
                            profile.ping = 0
                            profile.error = null
                            toClear.add(profile)
                        }
                    }
                    if (toClear.isNotEmpty()) {
                        ProfileManager.updateProfile(toClear)
                    }
                }
            }

            R.id.action_connection_test_delete_unavailable -> {
                runOnDefaultDispatcher {
                    val profiles = SagerDatabase.proxyDao.getByGroup(DataStore.currentGroupId())
                    val toClear = mutableListOf<ProxyEntity>()
                    if (profiles.isNotEmpty()) for (profile in profiles) {
                        if (profile.status != 0 && profile.status != 1) {
                            toClear.add(profile)
                        }
                    }
                    if (toClear.isNotEmpty()) {
                        onMainDispatcher {
                            MaterialAlertDialogBuilder(requireContext()).setTitle(R.string.confirm)
                                .setMessage(R.string.delete_confirm_prompt)
                                .setPositiveButton(R.string.yes) { _, _ ->
                                    for (profile in toClear) {
                                        adapter.groupFragments[DataStore.selectedGroup]?.adapter?.apply {
                                            val index = configurationIdList.indexOf(profile.id)
                                            if (index >= 0) {
                                                configurationIdList.removeAt(index)
                                                configurationList.remove(profile.id)
                                                notifyItemRemoved(index)
                                            }
                                        }
                                    }
                                    runOnDefaultDispatcher {
                                        for (profile in toClear) {
                                            ProfileManager.deleteProfile2(
                                                profile.groupId, profile.id
                                            )
                                        }
                                    }
                                }
                                .setNegativeButton(R.string.no, null)
                                .show()
                        }
                    }
                }
            }

            R.id.action_remove_duplicate -> {
                runOnDefaultDispatcher {
                    val profiles = SagerDatabase.proxyDao.getByGroup(DataStore.currentGroupId())
                    val toClear = mutableListOf<ProxyEntity>()
                    val uniqueProxies = LinkedHashSet<Protocols.Deduplication>()
                    for (pf in profiles) {
                        val proxy = Protocols.Deduplication(pf.requireBean(), pf.displayType())
                        if (!uniqueProxies.add(proxy)) {
                            toClear += pf
                        }
                    }
                    if (toClear.isEmpty()) {
                        onMainDispatcher {
                            snackbar(getString(R.string.no_duplicate)).show()
                        }
                    } else {
                        onMainDispatcher {
                            MaterialAlertDialogBuilder(requireContext()).setTitle(R.string.confirm)
                                .setMessage(
                                    getString(R.string.delete_confirm_prompt) + "\n" +
                                            toClear.mapIndexedNotNull { index, proxyEntity ->
                                                if (index < 20) {
                                                    proxyEntity.displayName()
                                                } else if (index == 20) {
                                                    "......"
                                                } else {
                                                    null
                                                }
                                            }.joinToString("\n")
                                )
                                .setPositiveButton(R.string.yes) { _, _ ->
                                    for (profile in toClear) {
                                        adapter.groupFragments[DataStore.selectedGroup]?.adapter?.apply {
                                            val index = configurationIdList.indexOf(profile.id)
                                            if (index >= 0) {
                                                configurationIdList.removeAt(index)
                                                configurationList.remove(profile.id)
                                                notifyItemRemoved(index)
                                            }
                                        }
                                    }
                                    runOnDefaultDispatcher {
                                        for (profile in toClear) {
                                            ProfileManager.deleteProfile2(
                                                profile.groupId, profile.id
                                            )
                                        }
                                    }
                                }
                                .setNegativeButton(R.string.no, null)
                                .show()
                        }
                    }
                }
            }

            R.id.action_remove_duplicate_strict -> {
                // 去重zy版：除名字外，其他配置完全相同的节点才视为重复
                runOnDefaultDispatcher {
                    val profiles = SagerDatabase.proxyDao.getByGroup(DataStore.currentGroupId())
                    val toClear = mutableListOf<ProxyEntity>()
                    val uniqueKeys = HashSet<String>()
                    for (pf in profiles) {
                        val key = pf.requireBean().strictDedupKey()
                        if (!uniqueKeys.add(key)) {
                            toClear += pf
                        }
                    }
                    if (toClear.isEmpty()) {
                        onMainDispatcher {
                            snackbar(getString(R.string.no_duplicate_strict)).show()
                        }
                    } else {
                        onMainDispatcher {
                            MaterialAlertDialogBuilder(requireContext()).setTitle(R.string.confirm)
                                .setMessage(
                                    getString(R.string.delete_confirm_prompt) + "\n" +
                                            toClear.mapIndexedNotNull { index, proxyEntity ->
                                                if (index < 20) {
                                                    proxyEntity.displayName()
                                                } else if (index == 20) {
                                                    "......"
                                                } else {
                                                    null
                                                }
                                            }.joinToString("\n")
                                )
                                .setPositiveButton(R.string.yes) { _, _ ->
                                    for (profile in toClear) {
                                        adapter.groupFragments[DataStore.selectedGroup]?.adapter?.apply {
                                            val index = configurationIdList.indexOf(profile.id)
                                            if (index >= 0) {
                                                configurationIdList.removeAt(index)
                                                configurationList.remove(profile.id)
                                                notifyItemRemoved(index)
                                            }
                                        }
                                    }
                                    runOnDefaultDispatcher {
                                        for (profile in toClear) {
                                            ProfileManager.deleteProfile2(
                                                profile.groupId, profile.id
                                            )
                                        }
                                    }
                                }
                                .setNegativeButton(R.string.no, null)
                                .show()
                        }
                    }
                }
            }

            R.id.action_connection_tcp_ping -> {
                pingTest(false)
            }

            R.id.action_connection_url_test -> {
                urlTest()
            }

            // ZyBox: 只测未测试节点
            R.id.action_connection_tcp_ping_untested -> {
                pingTest(false, onlyUntested = true)
            }

            R.id.action_connection_url_test_untested -> {
                urlTest(onlyUntested = true)
            }
        }
        return true
    }

    inner class TestDialog {
        val binding = LayoutProgressListBinding.inflate(layoutInflater)
        val builder = MaterialAlertDialogBuilder(requireContext()).setView(binding.root)
            .setPositiveButton(R.string.minimize) { _, _ ->
                minimize()
            }
            .setNegativeButton(android.R.string.cancel) { _, _ ->
                cancel()
            }
            .setCancelable(false)

        lateinit var cancel: () -> Unit
        lateinit var minimize: () -> Unit

        val dialogStatus = AtomicInteger(0) // 1: hidden 2: cancelled
        var notification: ConnectionTestNotification? = null

        val results: MutableSet<ProxyEntity> = ConcurrentHashMap.newKeySet()
        var proxyN = 0
        val finishedN = AtomicInteger(0)

        fun update(profile: ProxyEntity) {
            if (dialogStatus.get() != 2) {
                results.add(profile)
            }
            runOnMainDispatcher {
                val context = context ?: return@runOnMainDispatcher
                val progress = finishedN.addAndGet(1)
                val status = dialogStatus.get()
                notification?.updateNotification(
                    progress,
                    proxyN,
                    progress >= proxyN || status == 2
                )
                if (status >= 1) return@runOnMainDispatcher
                if (!isAdded) return@runOnMainDispatcher

                // refresh dialog

                var profileStatusText: String? = null
                var profileStatusColor = 0

                when (profile.status) {
                    -1 -> {
                        profileStatusText = profile.error
                        profileStatusColor = context.getColorAttr(android.R.attr.textColorSecondary)
                    }

                    0 -> {
                        profileStatusText = getString(R.string.connection_test_testing)
                        profileStatusColor = context.getColorAttr(android.R.attr.textColorSecondary)
                    }

                    1 -> {
                        profileStatusText = getString(R.string.available, profile.ping)
                        profileStatusColor = context.getColour(R.color.material_green_500)
                    }

                    2 -> {
                        profileStatusText = profile.error
                        profileStatusColor = context.getColour(R.color.material_red_500)
                    }

                    3 -> {
                        val err = profile.error ?: ""
                        val msg = Protocols.genFriendlyMsg(err)
                        profileStatusText = if (msg != err) msg else getString(R.string.unavailable)
                        profileStatusColor = context.getColour(R.color.material_red_500)
                    }
                }

                val text = SpannableStringBuilder().apply {
                    append("\n" + profile.displayName())
                    append("\n")
                    append(
                        profile.displayType(),
                        ForegroundColorSpan(context.getProtocolColor(profile.type)),
                        SPAN_EXCLUSIVE_EXCLUSIVE
                    )
                    append(" ")
                    append(
                        profileStatusText,
                        ForegroundColorSpan(profileStatusColor),
                        SPAN_EXCLUSIVE_EXCLUSIVE
                    )
                    append("\n")
                }

                binding.nowTesting.text = text
                binding.progress.text = "$progress / $proxyN"
            }
        }

    }

    @OptIn(DelicateCoroutinesApi::class)
    @Suppress("EXPERIMENTAL_API_USAGE")
    fun pingTest(icmpPing: Boolean, ids: Set<Long>? = null, onlyUntested: Boolean = false) {
        if (DataStore.runningTest) return else DataStore.runningTest = true
        val test = TestDialog()
        val dialog = test.builder.show()
        val testJobs = mutableListOf<Job>()
        val group = DataStore.currentGroup()

        val mainJob = runOnDefaultDispatcher {
            val profilesList = SagerDatabase.proxyDao.getByGroup(group.id).filter {
                if (ids != null && it.id !in ids) return@filter false
                if (onlyUntested && it.status > 0) return@filter false
                if (icmpPing) {
                    if (it.requireBean().canICMPing()) {
                        return@filter true
                    }
                } else {
                    if (it.requireBean().canTCPing()) {
                        return@filter true
                    }
                }
                return@filter false
            }
            test.proxyN = profilesList.size
            val profiles = ConcurrentLinkedQueue(profilesList)
            repeat(DataStore.connectionTestConcurrent) {
                testJobs.add(launch(Dispatchers.IO) {
                    while (isActive) {
                        val profile = profiles.poll() ?: break

                        profile.status = 0
                        var address = profile.requireBean().serverAddress
                        if (!address.isIpAddress()) {
                            try {
                                SagerNet.underlyingNetwork!!.getAllByName(address).apply {
                                    if (isNotEmpty()) {
                                        address = this[0].hostAddress
                                    }
                                }
                            } catch (ignored: UnknownHostException) {
                            }
                        }
                        if (!isActive) break
                        if (!address.isIpAddress()) {
                            profile.status = 2
                            profile.error = app.getString(R.string.connection_test_domain_not_found)
                            test.update(profile)
                            continue
                        }
                        try {
                            if (icmpPing) {
                                // removed
                            } else {
                                val socket =
                                    SagerNet.underlyingNetwork?.socketFactory?.createSocket()
                                        ?: Socket()
                                try {
                                    socket.soTimeout = 3000
                                    socket.bind(InetSocketAddress(0))
                                    val start = SystemClock.elapsedRealtime()
                                    socket.connect(
                                        InetSocketAddress(
                                            address, profile.requireBean().serverPort
                                        ), 3000
                                    )
                                    if (!isActive) break
                                    profile.status = 1
                                    profile.ping = (SystemClock.elapsedRealtime() - start).toInt()
                                    test.update(profile)
                                } finally {
                                    socket.closeQuietly()
                                }
                            }
                        } catch (e: Exception) {
                            if (!isActive) break
                            val message = e.readableMessage

                            if (icmpPing) {
                                profile.status = 2
                                profile.error = getString(R.string.connection_test_unreachable)
                            } else {
                                profile.status = 2
                                when {
                                    !message.contains("failed:") -> profile.error =
                                        getString(R.string.connection_test_timeout)

                                    else -> when {
                                        message.contains("ECONNREFUSED") -> {
                                            profile.error =
                                                getString(R.string.connection_test_refused)
                                        }

                                        message.contains("ENETUNREACH") -> {
                                            profile.error =
                                                getString(R.string.connection_test_unreachable)
                                        }

                                        else -> {
                                            profile.status = 3
                                            profile.error = message
                                        }
                                    }
                                }
                            }
                            test.update(profile)
                        }
                    }
                })
            }

            testJobs.joinAll()

            runOnMainDispatcher {
                test.cancel()
            }
        }
        test.cancel = {
            test.dialogStatus.set(2)
            dialog.dismiss()
            runOnDefaultDispatcher {
                mainJob.cancel()
                testJobs.forEach { it.cancel() }
                test.results.forEach {
                    try {
                        ProfileManager.updateProfile(it)
                    } catch (e: Exception) {
                        Logs.w(e)
                    }
                }
                GroupManager.postReload(DataStore.currentGroupId())
                DataStore.runningTest = false
            }
        }
        test.minimize = {
            test.dialogStatus.set(1)
            test.notification = ConnectionTestNotification(
                dialog.context,
                "[${group.displayName()}] ${getString(R.string.connection_test)}"
            )
            dialog.hide()
        }
    }

    @OptIn(DelicateCoroutinesApi::class)
    fun urlTest(ids: Set<Long>? = null, onlyUntested: Boolean = false) {
        if (DataStore.runningTest) return else DataStore.runningTest = true
        val test = TestDialog()
        val dialog = test.builder.show()
        val testJobs = mutableListOf<Job>()
        val group = DataStore.currentGroup()

        val mainJob = runOnDefaultDispatcher {
            val profilesList = SagerDatabase.proxyDao.getByGroup(group.id).filter {
                (ids == null || it.id in ids) && (!onlyUntested || it.status <= 0)
            }
            test.proxyN = profilesList.size
            val profiles = ConcurrentLinkedQueue(profilesList)
            repeat(DataStore.connectionTestConcurrent) {
                testJobs.add(launch(Dispatchers.IO) {
                    val urlTest = UrlTest() // note: this is NOT in bg process
                    while (isActive) {
                        val profile = profiles.poll() ?: break
                        profile.status = 0

                        try {
                            val result = urlTest.doTest(profile)
                            profile.status = 1
                            profile.ping = result
                        } catch (e: PluginManager.PluginNotFoundException) {
                            profile.status = 2
                            profile.error = e.readableMessage
                        } catch (e: Exception) {
                            profile.status = 3
                            profile.error = e.readableMessage
                        }

                        test.update(profile)
                    }
                })
            }

            testJobs.joinAll()

            runOnMainDispatcher {
                test.cancel()
            }
        }
        test.cancel = {
            test.dialogStatus.set(2)
            dialog.dismiss()
            runOnDefaultDispatcher {
                mainJob.cancel()
                testJobs.forEach { it.cancel() }
                test.results.forEach {
                    try {
                        ProfileManager.updateProfile(it)
                    } catch (e: Exception) {
                        Logs.w(e)
                    }
                }
                GroupManager.postReload(DataStore.currentGroupId())
                DataStore.runningTest = false
            }
        }
        test.minimize = {
            test.dialogStatus.set(1)
            test.notification = ConnectionTestNotification(
                dialog.context,
                "[${group.displayName()}] ${getString(R.string.connection_test)}"
            )
            dialog.hide()
        }
    }

    inner class GroupPagerAdapter : FragmentStateAdapter(this),
        ProfileManager.Listener,
        GroupManager.Listener {

        var selectedGroupIndex = 0
        var groupList: ArrayList<ProxyGroup> = ArrayList()
        var groupFragments: HashMap<Long, GroupFragment> = HashMap()

        fun reload(now: Boolean = false) {

            if (!select) {
                groupPager.unregisterOnPageChangeCallback(updateSelectedCallback)
            }

            runOnDefaultDispatcher {
                var newGroupList = ArrayList(SagerDatabase.groupDao.allGroups())
                if (newGroupList.isEmpty()) {
                    SagerDatabase.groupDao.createGroup(ProxyGroup(ungrouped = true))
                    newGroupList = ArrayList(SagerDatabase.groupDao.allGroups())
                }
                // ZyBox: 未分组自动迁移到默认导入分组"宇神神了"并删除（空或残留旧节点均处理，主页只显示导入分组）
                newGroupList.find { it.ungrouped }?.let { ungrouped ->
                    val zyGroup = newGroupList.find { it.name == "宇神神了" && !it.ungrouped }
                    if (zyGroup != null && ungrouped.id != zyGroup.id) {
                        val entities = SagerDatabase.proxyDao.getByGroup(ungrouped.id)
                        if (entities.isNotEmpty()) {
                            var order = SagerDatabase.proxyDao.nextOrder(zyGroup.id) ?: 1L
                            entities.forEach {
                                it.groupId = zyGroup.id
                                it.userOrder = order++
                            }
                            SagerDatabase.proxyDao.updateProxy(entities)
                        }
                        SagerDatabase.groupDao.deleteGroup(ungrouped)
                        newGroupList.remove(ungrouped)
                    } else if (SagerDatabase.proxyDao.countByGroup(ungrouped.id) == 0L) {
                        newGroupList.remove(ungrouped)
                    }
                }

                var selectedGroup = DataStore.currentGroupId()
                // ZyBox: 导入到新建分组时 createNewGroupForImport 已设置 DataStore.selectedGroup，
                // 优先用它；selectedItem 仅在无有效分组时兜底，避免 reload 把导入目标覆盖回旧分组
                if (selectedGroup <= 0L) selectedGroup = selectedItem?.groupId ?: -1L
                var set = false
                if (selectedGroup > 0L) {
                    selectedGroupIndex = newGroupList.indexOfFirst { it.id == selectedGroup }
                    if (selectedGroupIndex < 0) {
                        // 原选中分组已被迁移/删除（如未分组并入宇神神了），回退到第一个分组
                        selectedGroupIndex = 0
                        selectedGroup = if (newGroupList.isNotEmpty()) newGroupList[0].id else -1L
                    }
                    set = true
                } else if (groupList.size == 1) {
                    selectedGroup = groupList[0].id
                    if (DataStore.selectedGroup != selectedGroup) {
                        DataStore.selectedGroup = selectedGroup
                    }
                }

                val runFunc = if (now) activity?.let { it::runOnUiThread } else groupPager::post
                if (runFunc != null) {
                    runFunc {
                        val oldCount = groupList.size
                        groupList = newGroupList
                        // ZyBox: 防 ViewPager2 一致性崩溃——分组数量变小/选中页越界时先把 ViewPager2 跳回有效页再 notify
                        val target = if (groupList.isEmpty()) 0 else selectedGroupIndex.coerceIn(0, groupList.size - 1)
                        if (groupList.size < oldCount || target != groupPager.currentItem) {
                            if (groupPager.currentItem < groupList.size) {
                                groupPager.setCurrentItem(target, false)
                            } else {
                                groupPager.setCurrentItem(0, false)
                            }
                        }
                        notifyDataSetChanged()
                        if (set) groupPager.setCurrentItem(target, false)
                        val hideTab = groupList.size < 2
                        tabLayout.isGone = hideTab
                        toolbar.elevation = if (hideTab) 0F else dp2px(4).toFloat()
                        if (!select) {
                            groupPager.registerOnPageChangeCallback(updateSelectedCallback)
                        }
                    }
                }
            }
        }

        init {
            reload(true)
        }

        override fun getItemCount(): Int {
            return groupList.size
        }

        override fun createFragment(position: Int): Fragment {
            return GroupFragment().apply {
                proxyGroup = groupList[position]
                groupFragments[proxyGroup.id] = this
                if (position == selectedGroupIndex) {
                    selected = true
                }
            }
        }

        override fun getItemId(position: Int): Long {
            return groupList[position].id
        }

        override fun containsItem(itemId: Long): Boolean {
            return groupList.any { it.id == itemId }
        }

        override suspend fun groupAdd(group: ProxyGroup) {
            tabLayout.post {
                // ZyBox: 防御——添加新分组前清除残留的空未分组
                groupList.removeAll { it.ungrouped }
                groupList.add(group)

                if (groupList.any { !it.ungrouped }) tabLayout.post {
                    tabLayout.visibility = View.VISIBLE
                }

                notifyDataSetChanged()
                tabLayout.getTabAt(groupList.size - 1)?.select()
            }
        }

        override suspend fun groupRemoved(groupId: Long) {
            val index = groupList.indexOfFirst { it.id == groupId }
            if (index == -1) return

            tabLayout.post {
                groupList.removeAt(index)
                // ZyBox: 同上，全量刷新避免 itemId 集合变化引发的 ViewPager2 一致性崩溃
                notifyDataSetChanged()
            }
        }

        override suspend fun groupUpdated(group: ProxyGroup) {
            val index = groupList.indexOfFirst { it.id == group.id }
            if (index == -1) return

            tabLayout.post {
                tabLayout.getTabAt(index)?.text = group.displayName()
            }
        }

        override suspend fun groupUpdated(groupId: Long) = Unit

        override suspend fun onAdd(profile: ProxyEntity) {
            if (groupList.find { it.id == profile.groupId } == null) {
                DataStore.selectedGroup = profile.groupId
                reload()
            }
        }

        override suspend fun onUpdated(data: TrafficData) = Unit

        override suspend fun onUpdated(profile: ProxyEntity, noTraffic: Boolean) = Unit

        override suspend fun onRemoved(groupId: Long, profileId: Long) {
            val group = groupList.find { it.id == groupId } ?: return
            if (group.ungrouped && SagerDatabase.proxyDao.countByGroup(groupId) == 0L) {
                reload()
            }
        }
    }

    class GroupFragment : Fragment() {

        lateinit var proxyGroup: ProxyGroup
        var selected = false

        override fun onCreateView(
            inflater: LayoutInflater,
            container: ViewGroup?,
            savedInstanceState: Bundle?,
        ): View {
            return LayoutProfileListBinding.inflate(inflater).root
        }

        lateinit var undoManager: UndoSnackbarManager<ProxyEntity>
        var adapter: ConfigurationAdapter? = null

        override fun onSaveInstanceState(outState: Bundle) {
            super.onSaveInstanceState(outState)

            if (::proxyGroup.isInitialized) {
                outState.putParcelable("proxyGroup", proxyGroup)
            }
        }

        override fun onViewStateRestored(savedInstanceState: Bundle?) {
            super.onViewStateRestored(savedInstanceState)

            savedInstanceState?.getParcelable<ProxyGroup>("proxyGroup")?.also {
                proxyGroup = it
                onViewCreated(requireView(), null)
            }
        }

        private val isEnabled: Boolean
            get() {
                return DataStore.serviceState.let { it.canStop || it == BaseService.State.Stopped }
            }

        lateinit var layoutManager: LinearLayoutManager
        lateinit var configurationListView: RecyclerView

        val select by lazy {
            try {
                (parentFragment as ConfigurationFragment).select
            } catch (e: Exception) {
                Logs.e(e)
                false
            }
        }
        val selectedItem by lazy {
            try {
                (parentFragment as ConfigurationFragment).selectedItem
            } catch (e: Exception) {
                Logs.e(e)
                null
            }
        }

        override fun onResume() {
            super.onResume()

            if (::configurationListView.isInitialized && configurationListView.size == 0) {
                configurationListView.adapter = adapter
                runOnDefaultDispatcher {
                    adapter?.reloadProfiles()
                }
            } else if (!::configurationListView.isInitialized) {
                onViewCreated(requireView(), null)
            }
            checkOrderMenu()
            configurationListView.requestFocus()
        }

        fun checkOrderMenu() {
            if (select) return

            val pf = requireParentFragment() as? ToolbarFragment ?: return
            val menu = pf.toolbar.menu
            val origin = menu.findItem(R.id.action_order_origin)
            val byName = menu.findItem(R.id.action_order_by_name)
            val byDelay = menu.findItem(R.id.action_order_by_delay)
            when (proxyGroup.order) {
                GroupOrder.ORIGIN -> {
                    origin.isChecked = true
                }

                GroupOrder.BY_NAME -> {
                    byName.isChecked = true
                }

                GroupOrder.BY_DELAY -> {
                    byDelay.isChecked = true
                }
            }

            fun updateTo(order: Int) {
                if (proxyGroup.order == order) return
                runOnDefaultDispatcher {
                    proxyGroup.order = order
                    GroupManager.updateGroup(proxyGroup)
                }
            }

            origin.setOnMenuItemClickListener {
                it.isChecked = true
                updateTo(GroupOrder.ORIGIN)
                true
            }
            byName.setOnMenuItemClickListener {
                it.isChecked = true
                updateTo(GroupOrder.BY_NAME)
                true
            }
            byDelay.setOnMenuItemClickListener {
                it.isChecked = true
                updateTo(GroupOrder.BY_DELAY)
                true
            }

            // ZyBox: 排序与外观 → 布局（单列/双列）
            val layoutSingle = menu.findItem(R.id.action_layout_single)
            val layoutDouble = menu.findItem(R.id.action_layout_double)
            when (DataStore.groupLayoutMode) {
                0 -> layoutSingle.isChecked = true
                1 -> layoutDouble.isChecked = true
            }
            layoutSingle.setOnMenuItemClickListener {
                it.isChecked = true
                if (DataStore.groupLayoutMode != 0) {
                    DataStore.groupLayoutMode = 0
                    (parentFragment as? ConfigurationFragment)?.switchAllGroupFragmentsLayout()
                }
                true
            }
            layoutDouble.setOnMenuItemClickListener {
                it.isChecked = true
                if (DataStore.groupLayoutMode != 1) {
                    DataStore.groupLayoutMode = 1
                    (parentFragment as? ConfigurationFragment)?.switchAllGroupFragmentsLayout()
                }
                true
            }

            // ZyBox: 排序与外观 → 卡片（经典/描边）
            val cardClassic = menu.findItem(R.id.action_card_style_classic)
            val cardStroke = menu.findItem(R.id.action_card_style_stroke)
            when (DataStore.profileCardStyle) {
                1 -> cardStroke.isChecked = true
                else -> cardClassic.isChecked = true
            }
            cardClassic.setOnMenuItemClickListener {
                it.isChecked = true
                if (DataStore.profileCardStyle != 0) {
                    DataStore.profileCardStyle = 0
                    (parentFragment as? ConfigurationFragment)?.refreshAllGroupFragmentsCardStyle()
                }
                true
            }
            cardStroke.setOnMenuItemClickListener {
                it.isChecked = true
                if (DataStore.profileCardStyle != 1) {
                    DataStore.profileCardStyle = 1
                    (parentFragment as? ConfigurationFragment)?.refreshAllGroupFragmentsCardStyle()
                }
                true
            }
        }

        private fun setupLayoutManager() {
            layoutManager = if (DataStore.groupLayoutMode == 1) {
                FixedGridLayoutManager(configurationListView, 2)
            } else {
                FixedLinearLayoutManager(configurationListView)
            }
        }

        fun switchLayoutMode() {
            setupLayoutManager()
            configurationListView.layoutManager = layoutManager
            adapter?.notifyDataSetChanged()
        }

        override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
            if (!::proxyGroup.isInitialized) return

            configurationListView = view.findViewById(R.id.configuration_list)
            setupLayoutManager()
            configurationListView.layoutManager = layoutManager
            adapter = ConfigurationAdapter()
            ProfileManager.addListener(adapter!!)
            GroupManager.addListener(adapter!!)
            configurationListView.adapter = adapter
            configurationListView.setItemViewCacheSize(20)

            if (!select) {

                undoManager = UndoSnackbarManager(activity as MainActivity, adapter!!)

                ItemTouchHelper(object : ItemTouchHelper.SimpleCallback(
                    ItemTouchHelper.UP or ItemTouchHelper.DOWN, 0
                ) {
                    override fun getMovementFlags(
                        recyclerView: RecyclerView,
                        viewHolder: RecyclerView.ViewHolder
                    ): Int {
                        val dragFlags = if (DataStore.groupLayoutMode == 1) {
                            ItemTouchHelper.UP or ItemTouchHelper.DOWN or ItemTouchHelper.LEFT or ItemTouchHelper.RIGHT
                        } else {
                            ItemTouchHelper.UP or ItemTouchHelper.DOWN
                        }
                        return makeMovementFlags(dragFlags, 0)
                    }
                    override fun getSwipeDirs(
                        recyclerView: RecyclerView,
                        viewHolder: RecyclerView.ViewHolder,
                    ): Int {
                        return 0
                    }

                    override fun getDragDirs(
                        recyclerView: RecyclerView,
                        viewHolder: RecyclerView.ViewHolder,
                    ) = if (isEnabled) super.getDragDirs(recyclerView, viewHolder) else 0

                    override fun onSwiped(viewHolder: RecyclerView.ViewHolder, direction: Int) {
                    }

                    override fun onMove(
                        recyclerView: RecyclerView,
                        viewHolder: RecyclerView.ViewHolder, target: RecyclerView.ViewHolder,
                    ): Boolean {
                        adapter?.move(
                            viewHolder.bindingAdapterPosition, target.bindingAdapterPosition
                        )
                        return true
                    }

                    override fun clearView(
                        recyclerView: RecyclerView,
                        viewHolder: RecyclerView.ViewHolder,
                    ) {
                        super.clearView(recyclerView, viewHolder)
                        adapter?.commitMove()
                    }
                }).attachToRecyclerView(configurationListView)

            }

        }

        override fun onDestroy() {
            adapter?.let {
                ProfileManager.removeListener(it)
                GroupManager.removeListener(it)
            }

            super.onDestroy()

            if (!::undoManager.isInitialized) return
            undoManager.flush()
        }

        inner class ConfigurationAdapter : RecyclerView.Adapter<ConfigurationHolder>(),
            ProfileManager.Listener,
            GroupManager.Listener,
            UndoSnackbarManager.Interface<ProxyEntity> {

            init {
                setHasStableIds(true)
            }

            var configurationIdList: MutableList<Long> = mutableListOf()
            val configurationList = HashMap<Long, ProxyEntity>()

            private fun getItem(profileId: Long): ProxyEntity {
                var profile = configurationList[profileId]
                if (profile == null) {
                    profile = ProfileManager.getProfile(profileId)
                    if (profile != null) {
                        configurationList[profileId] = profile
                    }
                }
                return profile!!
            }

            private fun getItemAt(index: Int) = getItem(configurationIdList[index])

            override fun onCreateViewHolder(
                parent: ViewGroup,
                viewType: Int,
            ): ConfigurationHolder {
                return ConfigurationHolder(
                    LayoutInflater.from(parent.context)
                        .inflate(R.layout.layout_profile, parent, false)
                )
            }

            override fun getItemId(position: Int): Long {
                return configurationIdList[position]
            }

            override fun onBindViewHolder(holder: ConfigurationHolder, position: Int) {
                try {
                    holder.bind(getItemAt(position))
                } catch (ignored: NullPointerException) { // when group deleted
                }
            }

            override fun getItemCount(): Int {
                return configurationIdList.size
            }

            private val updated = HashSet<ProxyEntity>()

            fun filter(name: String) {
                if (name.isEmpty()) {
                    reloadProfiles()
                    return
                }
                val lower = name.lowercase()
                // ZyBox: 基于当前列表顺序（configurationIdList，已按当前排序方式排好）过滤，
                // 搜索结果跟随排序与外观里的排序（原始 / 名称 / 延时），不再按 HashMap 默认序显示
                val currentIds = ArrayList(configurationIdList)
                configurationIdList.clear()
                configurationIdList.addAll(currentIds.filter { id ->
                    val entity = configurationList[id] ?: return@filter false
                    entity.displayName().lowercase().contains(lower) ||
                            entity.displayType().lowercase().contains(lower) ||
                            entity.displayAddress().lowercase().contains(lower)
                })
                notifyDataSetChanged()
            }

            fun move(from: Int, to: Int) {
                val first = getItemAt(from)
                var previousOrder = first.userOrder
                val (step, range) = if (from < to) Pair(1, from until to) else Pair(
                    -1, to + 1 downTo from
                )
                for (i in range) {
                    val next = getItemAt(i + step)
                    val order = next.userOrder
                    next.userOrder = previousOrder
                    previousOrder = order
                    configurationIdList[i] = next.id
                    updated.add(next)
                }
                first.userOrder = previousOrder
                configurationIdList[to] = first.id
                updated.add(first)
                notifyItemMoved(from, to)
            }

            fun commitMove() = runOnDefaultDispatcher {
                updated.forEach { SagerDatabase.proxyDao.updateProxy(it) }
                updated.clear()
            }

            fun remove(pos: Int) {
                if (pos < 0) return
                configurationIdList.removeAt(pos)
                notifyItemRemoved(pos)
            }

            override fun undo(actions: List<Pair<Int, ProxyEntity>>) {
                for ((index, item) in actions) {
                    configurationListView.post {
                        configurationList[item.id] = item
                        configurationIdList.add(index, item.id)
                        notifyItemInserted(index)
                    }
                }
            }

            override fun commit(actions: List<Pair<Int, ProxyEntity>>) {
                val profiles = actions.map { it.second }
                runOnDefaultDispatcher {
                    for (entity in profiles) {
                        // ZyBox: 防御删除链路异常导致闪退
                        try {
                            ProfileManager.deleteProfile(entity.groupId, entity.id)
                        } catch (e: Exception) {
                            Logs.w("deleteProfile failed: ${e.message}")
                        }
                    }
                }
            }

            override suspend fun onAdd(profile: ProxyEntity) {
                if (profile.groupId != proxyGroup.id) return

                configurationListView.post {
                    if (::undoManager.isInitialized) {
                        undoManager.flush()
                    }
                    val pos = itemCount
                    configurationList[profile.id] = profile
                    configurationIdList.add(profile.id)
                    notifyItemInserted(pos)
                }
            }

            override suspend fun onUpdated(profile: ProxyEntity, noTraffic: Boolean) {
                if (profile.groupId != proxyGroup.id) return
                val index = configurationIdList.indexOf(profile.id)
                if (index < 0) return
                configurationListView.post {
                    if (::undoManager.isInitialized) {
                        undoManager.flush()
                    }
                    // ZyBox: 用新实体覆盖时保留列表中已有流量数据，避免切换节点/重载服务时
                    // 服务进程实体流量被清零导致上传下载速度消失且不恢复
                    val old = configurationList[profile.id]
                    if (old != null) {
                        profile.rx = old.rx
                        profile.tx = old.tx
                    }
                    configurationList[profile.id] = profile
                    notifyItemChanged(index)
                    //
                    val oldProfile = configurationList[profile.id]
                    if (noTraffic && oldProfile != null) {
                        runOnDefaultDispatcher {
                            onUpdated(
                                TrafficData(
                                    id = profile.id,
                                    rx = oldProfile.rx,
                                    tx = oldProfile.tx
                                )
                            )
                        }
                    }
                }
            }

            override suspend fun onUpdated(data: TrafficData) {
                try {
                    // ZyBox: 实时流量同步到列表实体，保证任何重 bind（切换/复用）都读到最新上传下载速度
                    configurationListView.post {
                        configurationList[data.id]?.let {
                            it.rx = data.rx
                            it.tx = data.tx
                        }
                    }
                    val index = configurationIdList.indexOf(data.id)
                    if (index != -1) {
                        val holder = layoutManager.findViewByPosition(index)
                            ?.let { configurationListView.getChildViewHolder(it) } as ConfigurationHolder?
                        if (holder != null) {
                            onMainDispatcher {
                                holder.bind(holder.entity, data)
                            }
                        }
                    }
                } catch (e: Exception) {
                    Logs.w(e)
                }
            }

            override suspend fun onRemoved(groupId: Long, profileId: Long) {
                if (groupId != proxyGroup.id) return
                val index = configurationIdList.indexOf(profileId)
                if (index < 0) return

                configurationListView.post {
                    configurationIdList.removeAt(index)
                    configurationList.remove(profileId)
                    notifyItemRemoved(index)
                }
            }

            override suspend fun groupAdd(group: ProxyGroup) = Unit
            override suspend fun groupRemoved(groupId: Long) = Unit

            override suspend fun groupUpdated(group: ProxyGroup) {
                if (group.id != proxyGroup.id) return
                proxyGroup = group
                reloadProfiles()
            }

            override suspend fun groupUpdated(groupId: Long) {
                if (groupId != proxyGroup.id) return
                proxyGroup = SagerDatabase.groupDao.getById(groupId)!!
                reloadProfiles()
            }

            fun reloadProfiles() {
                // ZyBox: 防御旧库缺列/坏数据导致 getByGroup 游标崩溃（保留日志便于定位）
                var newProfiles = try {
                    SagerDatabase.proxyDao.getByGroup(proxyGroup.id)
                } catch (e: Exception) {
                    Logs.w("reloadProfiles getByGroup failed: ${e.message}")
                    emptyList()
                }
                when (proxyGroup.order) {
                    GroupOrder.BY_NAME -> {
                        newProfiles = newProfiles.sortedBy { it.displayName() }

                    }

                    GroupOrder.BY_DELAY -> {
                        newProfiles =
                            newProfiles.sortedBy { if (it.status == 1) it.ping else 114514 }
                    }
                }

                configurationList.clear()
                configurationList.putAll(newProfiles.associateBy { it.id })
                val newProfileIds = newProfiles.map { it.id }

                var selectedProfileIndex = -1

                if (selected) {
                    val selectedProxy = selectedItem?.id ?: DataStore.selectedProxy
                    selectedProfileIndex = newProfileIds.indexOf(selectedProxy)
                }

                configurationListView.post {
                    configurationIdList.clear()
                    configurationIdList.addAll(newProfileIds)
                    notifyDataSetChanged()

                    if (selectedProfileIndex != -1) {
                        configurationListView.scrollTo(selectedProfileIndex, true)
                    } else if (newProfiles.isNotEmpty()) {
                        configurationListView.scrollTo(0, true)
                    }

                }
            }

        }

        val profileAccess = Mutex()
        val reloadAccess = Mutex()

        inner class ConfigurationHolder(val view: View) : RecyclerView.ViewHolder(view),
            PopupMenu.OnMenuItemClickListener {

            lateinit var entity: ProxyEntity

            val profileName: TextView = view.findViewById(R.id.profile_name)
            val profileType: TextView = view.findViewById(R.id.profile_type)
            val profileAddress: TextView = view.findViewById(R.id.profile_address)
            val profileStatus: TextView = view.findViewById(R.id.profile_status)

            val trafficText: TextView = view.findViewById(R.id.traffic_text)
            val editButton: ImageView = view.findViewById(R.id.edit)
            val doubleColumnMenuButton: ImageView = view.findViewById(R.id.double_column_menu)
            val shareLayout: LinearLayout = view.findViewById(R.id.share)
            val shareLayer: LinearLayout = view.findViewById(R.id.share_layer)
            val shareButton: ImageView = view.findViewById(R.id.shareIcon)
            val removeButton: ImageView = view.findViewById(R.id.remove)

            // ZyBox: 卡片默认背景（bind 时先恢复，避免多选/经典样式染色残留）
            val defaultCardBg =
                (view as com.google.android.material.card.MaterialCardView).cardBackgroundColor.defaultColor

            fun bind(proxyEntity: ProxyEntity, trafficData: TrafficData? = null) {
                val pf = parentFragment as? ConfigurationFragment ?: return

                entity = proxyEntity

                if (select) {
                    view.setOnClickListener {
                        (requireActivity() as SelectCallback).returnProfile(proxyEntity.id)
                    }
                } else if (pf.multiSelectMode) {
                    // ZyBox: 多选模式点击：普通模式切换选中；区间模式点击两个节点选中区间（含两端），选完自动退出区间模式
                    view.setOnClickListener {
                        val id = proxyEntity.id
                        if (pf.multiRangeMode) {
                            val anchor = pf.multiRangeAnchor
                            if (anchor == null) {
                                pf.multiRangeAnchor = id
                                pf.multiSelectedIds.add(id)
                            } else {
                                val list = (view.parent as? androidx.recyclerview.widget.RecyclerView)
                                    ?.adapter as? ConfigurationAdapter
                                val order = list?.configurationIdList
                                if (order != null) {
                                    val a = order.indexOf(anchor)
                                    val b = order.indexOf(id)
                                    if (a != -1 && b != -1) {
                                        val (start, end) = if (a <= b) a to b else b to a
                                        for (i in start..end) pf.multiSelectedIds.add(order[i])
                                    }
                                }
                                // 选中区间完成：退出区间模式，样式恢复经典/描边
                                pf.multiRangeMode = false
                                pf.multiRangeAnchor = null
                                pf.toolbar.menu.findItem(R.id.action_multi_range)?.setTitle(R.string.multi_range_btn)
                            }
                        } else {
                            if (!pf.multiSelectedIds.add(id)) pf.multiSelectedIds.remove(id)
                        }
                        (view.parent as? androidx.recyclerview.widget.RecyclerView)?.adapter?.notifyDataSetChanged()
                    }
                } else {
                    view.setOnClickListener {
                        runOnDefaultDispatcher {
                            var update: Boolean
                            var lastSelected: Long
                            profileAccess.withLock {
                                update = DataStore.selectedProxy != proxyEntity.id
                                lastSelected = DataStore.selectedProxy
                                DataStore.selectedProxy = proxyEntity.id
                                onMainDispatcher {
                                    // ZyBox: 点击选中即描边（不依赖连接），刷新整列描边状态
                                    (view.parent as? androidx.recyclerview.widget.RecyclerView)?.adapter?.notifyDataSetChanged()
                                }
                            }

                            if (update) {
                                ProfileManager.postUpdate(lastSelected)
                                if (DataStore.serviceState.canStop && reloadAccess.tryLock()) {
                                    SagerNet.reloadService()
                                    reloadAccess.unlock()
                                }
                            } else if (SagerNet.isTv) {
                                if (DataStore.serviceState.started) {
                                    SagerNet.stopService()
                                } else {
                                    SagerNet.startService()
                                }
                            }
                        }

                    }
                }

                profileName.text = proxyEntity.displayName()
                profileType.text = proxyEntity.displayType()
                profileType.setTextColor(requireContext().getProtocolColor(proxyEntity.type))

                var rx = proxyEntity.rx
                var tx = proxyEntity.tx
                if (trafficData != null) {
                    // use new data
                    tx = trafficData.tx
                    rx = trafficData.rx
                }

                val showTraffic = rx + tx != 0L
                if (showTraffic) {
                    trafficText.text = view.context.getString(
                        R.string.traffic,
                        Formatter.formatFileSize(view.context, tx),
                        Formatter.formatFileSize(view.context, rx)
                    )
                }

                var address = proxyEntity.displayAddress()
                if (showTraffic && address.length >= 30) {
                    address = address.substring(0, 27) + "..."
                }

                if (proxyEntity.requireBean().name.isBlank() || !pf.alwaysShowAddress) {
                    address = ""
                }

                profileAddress.text = address
                // ZyBox UI 3.0: 地址行与流量行分开控制（新布局下两者不在同一行）
                profileAddress.isGone = address.isBlank()
                // ZyBox: 上传/下载速度独立显示在节点名下方，不占用延迟位
                trafficText.isGone = !showTraffic

                if (proxyEntity.status <= 0) {
                    // ZyBox: 延迟位保持测速状态提示（速度已移到名字下方）
                    profileStatus.text = if (proxyEntity.status == -1) {
                        getString(R.string.connection_test_testing)
                    } else {
                        ""
                    }
                    profileStatus.setTextColor(requireContext().getColorAttr(android.R.attr.textColorSecondary))
                } else if (proxyEntity.status == 1) {
                    profileStatus.text = getString(R.string.available, proxyEntity.ping)
                    profileStatus.setTextColor(requireContext().getColour(R.color.material_green_500))
                } else {
                    profileStatus.setTextColor(requireContext().getColour(R.color.material_red_500))
                    if (proxyEntity.status == 2) {
                        profileStatus.text = proxyEntity.error
                    }
                }

                if (proxyEntity.status == 3) {
                    val err = proxyEntity.error ?: "<?>"
                    val msg = Protocols.genFriendlyMsg(err)
                    profileStatus.text = if (msg != err) msg else getString(R.string.unavailable)
                    profileStatus.setOnClickListener {
                        alert(err).tryToShow()
                    }
                } else {
                    profileStatus.setOnClickListener(null)
                }

                // ZyBox: 状态为空时收起右侧弹性空白，避免卡片内大片空白
                val hasStatusText = !profileStatus.text.isNullOrEmpty()
                profileStatus.isVisible = hasStatusText

                editButton.setOnClickListener {
                    it.context.startActivity(
                        proxyEntity.settingIntent(
                            it.context, proxyGroup.type == GroupType.SUBSCRIPTION
                        )
                    )
                }
                doubleColumnMenuButton.setOnClickListener {
                    showDoubleColumnMenu(it, entity)
                }

                removeButton.setOnClickListener {
                    adapter?.let {
                        val index = it.configurationIdList.indexOf(proxyEntity.id)
                        it.remove(index)
                        undoManager.remove(index to proxyEntity)
                    }
                }

                proxyEntity.nekoBean?.apply {
                    shareLayout.isGone = true
                }

                // ZyBox: 按钮可见性同步设置（不包 async），避免双列下按钮闪现/空白
                val isDoubleColumn = layoutManager is FixedGridLayoutManager
                if (pf.multiSelectMode) {
                    editButton.isGone = true
                    shareLayout.isGone = true
                    removeButton.isGone = true
                    doubleColumnMenuButton.isGone = true
                } else if (isDoubleColumn) {
                    editButton.isGone = true
                    shareLayout.isGone = true
                    removeButton.isGone = true
                    doubleColumnMenuButton.isVisible = true
                } else {
                    val selectOrChain = select || proxyEntity.type == ProxyEntity.TYPE_CHAIN
                    shareLayout.isGone = selectOrChain
                    editButton.isGone = select
                    removeButton.isGone = select
                    doubleColumnMenuButton.isGone = true
                }

                runOnDefaultDispatcher {
                    val selected = (selectedItem?.id ?: DataStore.selectedProxy) == proxyEntity.id
                    val started =
                        selected && DataStore.serviceState.started && DataStore.currentProfile == proxyEntity.id
                    onMainDispatcher {
                        editButton.isEnabled = !started
                        removeButton.isEnabled = !started
                        // ZyBox: 排序与外观 → 卡片样式（经典=左侧主题色竖条 / 描边=整卡描边）
                        val card = view as com.google.android.material.card.MaterialCardView
                        val ctx = view.context
                        val selectedBar = view.findViewById<android.view.View>(R.id.profile_selected_bar)
                        val primary = ctx.getColorAttr(io.nekohasekai.sagernet.R.attr.colorPrimary)
                        // 先恢复默认背景，避免多选/经典染色残留
                        card.setCardBackgroundColor(defaultCardBg)
                        if (DataStore.profileCardStyle == 1) {
                            card.strokeWidth = if (selected) dp2px(2) else dp2px(1)
                            card.strokeColor = if (selected) {
                                primary
                            } else {
                                ctx.getColour(io.nekohasekai.sagernet.R.color.card_stroke)
                            }
                            card.cardElevation = 0f
                            selectedBar.setBackgroundColor(android.graphics.Color.TRANSPARENT)
                        } else {
                            card.strokeWidth = 0
                            card.cardElevation = ctx.resources.getDimension(io.nekohasekai.sagernet.R.dimen.profile_card_elevation_classic)
                            // ZyBox: 经典样式选中时左侧粗竖条（主题色），未选中透明
                            selectedBar.setBackgroundColor(
                                if (selected && !pf.multiSelectMode) primary
                                else android.graphics.Color.TRANSPARENT
                            )
                        }
                        // ZyBox: 区间选择模式选中态：独立新样式（主题色浅底+主题色描边），区别于经典/描边
                        if (pf.multiSelectMode && pf.multiRangeMode) {
                            val rangeSel = pf.multiSelectedIds.contains(proxyEntity.id)
                            card.strokeWidth = if (rangeSel) dp2px(2) else 0
                            card.strokeColor = if (rangeSel) primary else android.graphics.Color.TRANSPARENT
                            card.cardElevation = 0f
                            card.setCardBackgroundColor(
                                if (rangeSel) (primary and 0x00FFFFFF) or (0x14 shl 24) else defaultCardBg
                            )
                            selectedBar.setBackgroundColor(android.graphics.Color.TRANSPARENT)
                        } else if (pf.multiSelectMode) {
                            val multiSel = pf.multiSelectedIds.contains(proxyEntity.id)
                            if (DataStore.profileCardStyle == 1) {
                                card.strokeWidth = if (multiSel) dp2px(2) else dp2px(1)
                                card.strokeColor = if (multiSel) {
                                    primary
                                } else {
                                    ctx.getColour(io.nekohasekai.sagernet.R.color.card_stroke)
                                }
                                card.setCardBackgroundColor(defaultCardBg)
                                selectedBar.setBackgroundColor(android.graphics.Color.TRANSPARENT)
                            } else {
                                card.strokeWidth = 0
                                card.setCardBackgroundColor(defaultCardBg)
                                selectedBar.setBackgroundColor(
                                    if (multiSel) primary else android.graphics.Color.TRANSPARENT
                                )
                            }
                        }
                    }


                    fun showShare(anchor: View) {
                        val popup = PopupMenu(requireContext(), anchor)
                        popup.menuInflater.inflate(R.menu.profile_share_menu, popup.menu)

                        when {
                            !proxyEntity.haveStandardLink() -> {
                                popup.menu.findItem(R.id.action_group_qr).subMenu?.removeItem(R.id.action_standard_qr)
                                popup.menu.findItem(R.id.action_group_qr).subMenu?.removeItem(R.id.action_standard_ping_qr)
                                popup.menu.findItem(R.id.action_group_clipboard).subMenu?.removeItem(
                                    R.id.action_standard_clipboard
                                )
                                popup.menu.findItem(R.id.action_group_clipboard).subMenu?.removeItem(
                                    R.id.action_standard_ping_clipboard
                                )
                            }

                            !proxyEntity.haveLink() -> {
                                popup.menu.removeItem(R.id.action_group_qr)
                                popup.menu.removeItem(R.id.action_group_clipboard)
                            }
                        }

                        if (proxyEntity.nekoBean != null) {
                            popup.menu.removeItem(R.id.action_group_configuration)
                        }

                        popup.setOnMenuItemClickListener(this@ConfigurationHolder)
                        popup.show()
                    }

                    if (!(select || proxyEntity.type == ProxyEntity.TYPE_CHAIN)) {
                        onMainDispatcher {
                            shareLayer.setBackgroundColor(Color.TRANSPARENT)
                            shareButton.setImageResource(R.drawable.ic_social_share)
                            shareButton.setColorFilter(Color.GRAY)
                            shareButton.isVisible = true

                            shareLayout.setOnClickListener {
                                showShare(it)
                            }
                        }
                    }
                }

            }

            fun showDoubleColumnMenu(anchor: View, proxyEntity: ProxyEntity) {
                val popup = PopupMenu(requireContext(), anchor)
                popup.menuInflater.inflate(R.menu.double_column_item_menu, popup.menu)
                if (select) popup.menu.removeItem(R.id.action_delete)
                popup.setOnMenuItemClickListener { menuItem ->
                    when (menuItem.itemId) {
                        R.id.action_edit -> {
                            anchor.context.startActivity(
                                proxyEntity.settingIntent(
                                    anchor.context, proxyGroup.type == GroupType.SUBSCRIPTION
                                )
                            )
                            true
                        }

                        R.id.action_share -> {
                            showShareMenu(anchor, proxyEntity)
                            true
                        }

                        R.id.action_delete -> {
                            // ZyBox: 主线程删除（notifyItemRemoved 不能在后台线程调用），与按钮删除行为一致并支持撤销
                            val index = adapter?.configurationIdList?.indexOf(proxyEntity.id)
                            if (index != null && index >= 0) {
                                adapter?.remove(index)
                                if (::undoManager.isInitialized) {
                                    undoManager.remove(index to proxyEntity)
                                }
                            }
                            true
                        }

                        else -> false
                    }
                }
                popup.show()
            }

            private fun showShareMenu(anchor: View, proxyEntity: ProxyEntity) {
                val popup = PopupMenu(requireContext(), anchor)
                popup.menuInflater.inflate(R.menu.profile_share_menu, popup.menu)
                when {
                    !proxyEntity.haveStandardLink() -> {
                        popup.menu.findItem(R.id.action_group_qr).subMenu?.removeItem(R.id.action_standard_qr)
                        popup.menu.findItem(R.id.action_group_qr).subMenu?.removeItem(R.id.action_standard_ping_qr)
                        popup.menu.findItem(R.id.action_group_clipboard).subMenu?.removeItem(
                            R.id.action_standard_clipboard
                        )
                        popup.menu.findItem(R.id.action_group_clipboard).subMenu?.removeItem(
                            R.id.action_standard_ping_clipboard
                        )
                    }

                    !proxyEntity.haveLink() -> {
                        popup.menu.removeItem(R.id.action_group_qr)
                        popup.menu.removeItem(R.id.action_group_clipboard)
                    }
                }
                if (proxyEntity.nekoBean != null) {
                    popup.menu.removeItem(R.id.action_group_configuration)
                }
                popup.setOnMenuItemClickListener(this@ConfigurationHolder)
                popup.show()
            }


            var currentName = ""
            fun showCode(link: String) {
                QRCodeDialog(link, currentName).showAllowingStateLoss(parentFragmentManager)
            }

            fun export(link: String) {
                val success = SagerNet.trySetPrimaryClip(link)
                (activity as MainActivity).snackbar(if (success) R.string.action_export_msg else R.string.action_export_err)
                    .show()
            }

            override fun onMenuItemClick(item: MenuItem): Boolean {
                try {
                    currentName = entity.displayName()!!
                    when (item.itemId) {
                        R.id.action_standard_qr -> showCode(entity.toStdLink())
                        R.id.action_standard_ping_qr -> showCode(
                            entity.toStdLink(compact = true) + entity.pingExportSuffix()
                        )
                        R.id.action_standard_clipboard -> export(entity.toStdLink())
                        R.id.action_standard_ping_clipboard -> export(
                            entity.toStdLink(compact = true) + entity.pingExportSuffix()
                        )
                        R.id.action_universal_qr -> showCode(entity.requireBean().toUniversalLink())
                        R.id.action_universal_clipboard -> export(
                            entity.requireBean().toUniversalLink()
                        )

                        R.id.action_config_export_clipboard -> export(entity.exportConfig().first)
                        R.id.action_config_export_file -> {
                            val cfg = entity.exportConfig()
                            DataStore.serverConfig = cfg.first
                            startFilesForResult(
                                (parentFragment as ConfigurationFragment).exportConfig, cfg.second
                            )
                        }
                    }
                } catch (e: Exception) {
                    Logs.w(e)
                    (activity as MainActivity).snackbar(e.readableMessage).show()
                    return true
                }
                return true
            }
        }

    }

    private val exportConfig =
        registerForActivityResult(ActivityResultContracts.CreateDocument()) { data ->
            if (data != null) {
                runOnDefaultDispatcher {
                    try {
                        (requireActivity() as MainActivity).contentResolver.openOutputStream(data)!!
                            .bufferedWriter()
                            .use {
                                it.write(DataStore.serverConfig)
                            }
                        onMainDispatcher {
                            snackbar(getString(R.string.action_export_msg)).show()
                        }
                    } catch (e: Exception) {
                        Logs.w(e)
                        onMainDispatcher {
                            snackbar(e.readableMessage).show()
                        }
                    }

                }
            }
        }

    private fun cancelSearch(searchView: SearchView) {
        searchView.onActionViewCollapsed()
        searchView.clearFocus()
    }

}
