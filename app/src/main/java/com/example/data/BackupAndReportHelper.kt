package com.example.data

import android.content.Context
import android.print.PrintAttributes
import android.print.PrintManager
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject

/**
 * Workspace JSON backup generator and Berita Acara Stok Opname PDF/Print helper.
 * Uses only Android platform APIs (org.json + PrintManager + JS-disabled WebView).
 */
object BackupAndReportHelper {

    fun suggestedBackupFileName(): String {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
        return "Backup_StokOpname_$stamp.json"
    }

    fun buildWorkspaceBackupJsonBytes(
        workspaceTitle: String,
        exportedByEmail: String,
        masterItems: List<MasterItem>,
        members: List<WorkspaceMember>,
        sessionsWithEntries: List<Pair<OpnameSession, List<OpnameEntry>>>
    ): ByteArray {
        val root = JSONObject().apply {
            put("appName", "StokOpname")
            put("appVersion", AppConfig.APP_VERSION)
            put("exportedAt", SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).format(Date()))
            put("exportedBy", exportedByEmail)
            put("workspaceTitle", workspaceTitle)

            val masterArr = JSONArray()
            masterItems.forEach { item ->
                masterArr.put(
                    JSONObject().apply {
                        put("id", item.id)
                        put("itemCode", item.itemCode)
                        put("description", item.description)
                        put("um", item.um)
                        put("location", item.location)
                        put("gudang", item.gudang)
                        put("customer", AppConfig.normalizeCustomerForItem(item.gudang, item.location, item.customer))
                        put("qty", item.qty)
                    }
                )
            }
            put("masterItems", masterArr)

            val membersArr = JSONArray()
            members.forEach { m ->
                membersArr.put(
                    JSONObject().apply {
                        put("email", m.email)
                        put("displayName", m.displayName)
                        put("role", m.role)
                    }
                )
            }
            put("members", membersArr)

            val sessionsArr = JSONArray()
            sessionsWithEntries.forEach { (s, entries) ->
                val entriesArr = JSONArray()
                entries.forEach { e ->
                    entriesArr.put(
                        JSONObject().apply {
                            put("id", e.id)
                            put("masterItemId", e.masterItemId)
                            put("itemCode", e.itemCode)
                            put("description", e.description)
                            put("um", e.um)
                            put("location", e.location)
                            put("gudang", e.gudang)
                            put("customer", AppConfig.normalizeCustomerForItem(e.gudang, e.location, e.customer))
                            put("systemQty", e.systemQty)
                            put("actualQty", e.actualQty)
                            put("variance", e.variance)
                            put("note", e.note)
                            put("unlisted", e.unlisted)
                        }
                    )
                }
                sessionsArr.put(
                    JSONObject().apply {
                        put("id", s.id)
                        put("sessionDate", s.sessionDate)
                        put("title", s.title)
                        put("warehouse", s.warehouse)
                        put("picCounter", s.picCounter)
                        put("picChecker", s.picChecker)
                        put("notes", s.notes)
                        put("status", s.status)
                        put("totalItems", s.totalItems)
                        put("matchedItems", s.matchedItems)
                        put("varianceItems", s.varianceItems)
                        put("createdByRole", s.createdByRole)
                        put("createdByEmail", s.createdByEmail)
                        put("entries", entriesArr)
                    }
                )
            }
            put("sessions", sessionsArr)
        }
        return root.toString(2).toByteArray(Charsets.UTF_8)
    }

    const val MAX_BACKUP_FILE_BYTES = 10 * 1024 * 1024
    const val MAX_BACKUP_MASTER_ITEMS = 50_000
    const val MAX_BACKUP_SESSIONS = 500
    const val MAX_BACKUP_TOTAL_ENTRIES = 50_000
    private val DATE_REGEX = Regex("^\\d{4}-\\d{2}-\\d{2}$")
    private val SAFE_ID_REGEX = Regex("[^a-zA-Z0-9_\\-]")

    data class BackupEntryPayload(
        val masterItemId: String,
        val itemCode: String,
        val description: String,
        val um: String,
        val location: String,
        val gudang: String,
        val customer: String,
        val systemQty: Double,
        val actualQty: Double,
        val variance: Double,
        val note: String,
        val unlisted: Boolean
    )

    data class BackupSessionPayload(
        val sessionDate: String,
        val title: String,
        val warehouse: String,
        val picCounter: String,
        val picChecker: String,
        val notes: String,
        val status: String,
        val createdByEmail: String,
        val entries: List<BackupEntryPayload>
    )

    data class BackupRestorePayload(
        val workspaceTitle: String,
        val exportedAt: String,
        val masterItems: List<MasterItemDraft>,
        val sessions: List<BackupSessionPayload>,
        val totalEntryCount: Int
    )

    fun parseAndValidateBackupJson(bytes: ByteArray): Result<BackupRestorePayload> = runCatching {
        require(bytes.isNotEmpty()) { "File backup kosong." }
        require(bytes.size <= MAX_BACKUP_FILE_BYTES) {
            "Ukuran file backup melebihi batas maksimal ${MAX_BACKUP_FILE_BYTES / (1024 * 1024)} MB."
        }
        val text = String(bytes, Charsets.UTF_8).removePrefix("\uFEFF")
        val root = JSONObject(text)
        val hasMaster = root.has("masterItems") && !root.isNull("masterItems")
        val hasSessions = root.has("sessions") && !root.isNull("sessions")
        require(hasMaster || hasSessions) {
            "Format JSON tidak dikenali. Pastikan file berasal dari fitur Backup Lengkap StokOpname."
        }

        val workspaceTitle = root.optString("workspaceTitle", "").trim().take(100)
        val exportedAt = root.optString("exportedAt", "").trim().take(40)
        val fallbackDate = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

        val masterItems = mutableListOf<MasterItemDraft>()
        if (hasMaster) {
            val arr = root.getJSONArray("masterItems")
            require(arr.length() <= MAX_BACKUP_MASTER_ITEMS) {
                "Jumlah Master Data melebihi batas aman ($MAX_BACKUP_MASTER_ITEMS item)."
            }
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val code = obj.optString("itemCode", "").trim().take(64)
                val desc = obj.optString("description", "").trim().take(160)
                if (code.isBlank() || desc.isBlank()) continue
                val gudang = obj.optString("gudang", "").trim().take(80)
                val location = obj.optString("location", "").trim().take(60)
                val customer = AppConfig.normalizeCustomerForItem(
                    gudang,
                    location,
                    obj.optString("customer", "")
                )
                val um = obj.optString("um", "Pcs").trim().ifBlank { "Pcs" }.take(24)
                val qty = QtyUtils.clampQty(obj.optDouble("qty", 0.0).takeIf { it.isFinite() } ?: 0.0)
                masterItems.add(
                    MasterItemDraft(
                        itemCode = code,
                        description = desc,
                        um = um,
                        location = location,
                        gudang = gudang,
                        qty = qty,
                        customer = customer
                    )
                )
            }
        }

        val sessions = mutableListOf<BackupSessionPayload>()
        var totalEntries = 0
        if (hasSessions) {
            val sArr = root.getJSONArray("sessions")
            require(sArr.length() <= MAX_BACKUP_SESSIONS) {
                "Jumlah sesi melebihi batas aman ($MAX_BACKUP_SESSIONS sesi)."
            }
            for (i in 0 until sArr.length()) {
                val sObj = sArr.optJSONObject(i) ?: continue
                val title = sObj.optString("title", "").trim().take(100)
                if (title.isBlank()) continue
                val rawDate = sObj.optString("sessionDate", "").trim()
                val sessionDate = if (DATE_REGEX.matches(rawDate)) rawDate else fallbackDate
                val status = if (sObj.optString("status", "DRAFT").trim().equals("SELESAI", ignoreCase = true)) {
                    SessionStatus.SELESAI.wireValue
                } else {
                    SessionStatus.DRAFT.wireValue
                }
                val entries = mutableListOf<BackupEntryPayload>()
                val eArr = sObj.optJSONArray("entries")
                if (eArr != null) {
                    totalEntries += eArr.length()
                    require(totalEntries <= MAX_BACKUP_TOTAL_ENTRIES) {
                        "Total baris hitungan melebihi batas aman ($MAX_BACKUP_TOTAL_ENTRIES baris)."
                    }
                    for (j in 0 until eArr.length()) {
                        val eObj = eArr.optJSONObject(j) ?: continue
                        val itemCode = eObj.optString("itemCode", "").trim().take(64)
                        val description = eObj.optString("description", "").trim().take(160)
                        if (itemCode.isBlank() || description.isBlank()) continue
                        val gudang = eObj.optString("gudang", "").trim().take(80)
                        val location = eObj.optString("location", "").trim().take(60)
                        val unlisted = eObj.optBoolean("unlisted", false)
                        val systemQty = if (unlisted) 0.0 else QtyUtils.clampQty(
                            eObj.optDouble("systemQty", 0.0).takeIf { it.isFinite() } ?: 0.0
                        )
                        val actualQty = QtyUtils.clampQty(
                            eObj.optDouble("actualQty", 0.0).takeIf { it.isFinite() } ?: 0.0
                        )
                        val rawMasterId = eObj.optString("masterItemId", "").trim()
                            .replace(SAFE_ID_REGEX, "_")
                            .take(128)
                            .ifBlank { "restored_${i}_${j}" }
                        entries.add(
                            BackupEntryPayload(
                                masterItemId = rawMasterId,
                                itemCode = itemCode,
                                description = description,
                                um = eObj.optString("um", "Pcs").trim().ifBlank { "Pcs" }.take(24),
                                location = location,
                                gudang = gudang,
                                customer = AppConfig.normalizeCustomerForItem(
                                    gudang,
                                    location,
                                    eObj.optString("customer", "")
                                ),
                                systemQty = systemQty,
                                actualQty = actualQty,
                                variance = QtyUtils.computeVariance(actualQty, systemQty),
                                note = eObj.optString("note", "").trim().take(240),
                                unlisted = unlisted
                            )
                        )
                    }
                }
                sessions.add(
                    BackupSessionPayload(
                        sessionDate = sessionDate,
                        title = title,
                        warehouse = sObj.optString("warehouse", "").trim().take(80),
                        picCounter = sObj.optString("picCounter", "-").trim().ifBlank { "-" }.take(80),
                        picChecker = sObj.optString("picChecker", "-").trim().ifBlank { "-" }.take(80),
                        notes = sObj.optString("notes", "").trim().take(400),
                        status = status,
                        createdByEmail = sObj.optString("createdByEmail", "").trim().lowercase().take(120),
                        entries = entries
                    )
                )
            }
        }

        require(masterItems.isNotEmpty() || sessions.isNotEmpty()) {
            "File backup tidak berisi Master Data maupun Sesi Opname yang valid."
        }

        BackupRestorePayload(
            workspaceTitle = workspaceTitle,
            exportedAt = exportedAt,
            masterItems = masterItems,
            sessions = sessions,
            totalEntryCount = totalEntries
        )
    }

    // Hold a short-lived reference until PrintManager takes over the document adapter.
    @Volatile
    private var activePrintWebView: WebView? = null

    fun printBeritaAcara(
        context: Context,
        workspaceTitle: String,
        session: OpnameSession,
        entries: List<OpnameEntry>,
        printedByEmail: String,
        onError: (String) -> Unit = {}
    ) {
        try {
            val html = buildBeritaAcaraHtml(workspaceTitle, session, entries, printedByEmail)
            val webView = WebView(context)
            webView.settings.javaScriptEnabled = false
            webView.settings.allowFileAccess = false
            webView.settings.allowContentAccess = false
            webView.webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(
                    view: WebView?,
                    request: WebResourceRequest?
                ): Boolean = true

                override fun onPageFinished(view: WebView?, url: String?) {
                    try {
                        val printManager = context.getSystemService(Context.PRINT_SERVICE) as? PrintManager
                        if (printManager == null) {
                            onError("Layanan cetak PDF tidak tersedia di perangkat ini.")
                            return
                        }
                        val safeTitle = session.title.replace(Regex("[^a-zA-Z0-9\\-_ ]"), "").trim()
                            .replace(Regex("\\s+"), "_").take(32).ifBlank { "Opname" }
                        val jobName = "Berita_Acara_${session.sessionDate}_$safeTitle"
                        val adapter = webView.createPrintDocumentAdapter(jobName)
                        printManager.print(
                            jobName,
                            adapter,
                            PrintAttributes.Builder()
                                .setMediaSize(PrintAttributes.MediaSize.ISO_A4)
                                .build()
                        )
                    } catch (e: Exception) {
                        onError(e.localizedMessage ?: "Gagal membuka dialog cetak PDF.")
                    } finally {
                        activePrintWebView = null
                    }
                }
            }
            activePrintWebView = webView
            webView.loadDataWithBaseURL(null, html, "text/html", "UTF-8", null)
        } catch (e: Exception) {
            activePrintWebView = null
            onError(e.localizedMessage ?: "Gagal menyiapkan Berita Acara.")
        }
    }

    private fun buildBeritaAcaraHtml(
        workspaceTitle: String,
        session: OpnameSession,
        entries: List<OpnameEntry>,
        printedByEmail: String
    ): String {
        val printedAt = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale("id", "ID")).format(Date())
        val summaries = OpnameAggregations.summarizeByItem(entries)
        val matched = summaries.count { !it.unlisted && QtyUtils.isZero(it.netVariance) }
        val variance = summaries.count { !it.unlisted && !QtyUtils.isZero(it.netVariance) }
        val unlisted = summaries.count { it.unlisted }
        val totalSys = QtyUtils.roundQty(summaries.sumOf { it.systemQty })
        val totalAct = QtyUtils.roundQty(summaries.sumOf { it.totalActualQty })
        val totalVar = QtyUtils.computeVariance(totalAct, totalSys)

        val rowsHtml = if (summaries.isEmpty()) {
            """<tr><td colspan="11" style="text-align:center;color:#64748b;padding:16px;">Belum ada item yang dihitung pada sesi ini.</td></tr>"""
        } else {
            summaries.mapIndexed { idx, s ->
                val statusLabel = when {
                    s.unlisted -> "TEMUAN"
                    QtyUtils.isZero(s.netVariance) -> "SESUAI"
                    s.netVariance > 0 -> "LEBIH"
                    else -> "KURANG"
                }
                val badgeClass = when {
                    s.unlisted -> "warn"
                    QtyUtils.isZero(s.netVariance) -> "ok"
                    s.netVariance > 0 -> "warn"
                    else -> "err"
                }
                val customerText = AppConfig.normalizeCustomerForItem(s.gudang, s.location, s.customer)
                """
                <tr>
                    <td class="c">${idx + 1}</td>
                    <td class="mono">${esc(s.itemCode)}</td>
                    <td>${esc(s.description)}</td>
                    <td class="c">${esc(s.um)}</td>
                    <td>${esc(s.gudang.ifBlank { "-" })}</td>
                    <td>${esc(s.location.ifBlank { "-" })}</td>
                    <td>${esc(customerText.ifBlank { "-" })}</td>
                    <td class="r mono">${esc(QtyUtils.formatQty(s.systemQty))}</td>
                    <td class="r mono">${esc(QtyUtils.formatQty(s.totalActualQty))}</td>
                    <td class="r mono">${esc(QtyUtils.formatSignedQty(s.netVariance))}</td>
                    <td class="c"><span class="badge $badgeClass">$statusLabel</span></td>
                </tr>
                """.trimIndent()
            }.joinToString("\n")
        }

        val notesHtml = if (session.notes.isNotBlank()) {
            """<div class="notes"><strong>Catatan Sesi:</strong> ${esc(session.notes)}</div>"""
        } else ""

        return """
        <!DOCTYPE html>
        <html lang="id">
        <head>
          <meta charset="UTF-8" />
          <title>Berita Acara Stok Opname</title>
          <style>
            @page { size: A4; margin: 14mm 12mm; }
            body { font-family: Arial, Helvetica, sans-serif; color: #0f172a; font-size: 11px; margin: 0; }
            .header { border-bottom: 2px solid #0f766e; padding-bottom: 10px; margin-bottom: 12px; display: flex; justify-content: space-between; align-items: flex-end; }
            .header h1 { margin: 0; font-size: 18px; color: #0f172a; letter-spacing: 0.3px; }
            .header .sub { font-size: 11px; color: #475569; margin-top: 2px; }
            .meta-grid { width: 100%; border-collapse: collapse; margin-bottom: 12px; }
            .meta-grid td { padding: 5px 8px; border: 1px solid #cbd5e1; vertical-align: top; }
            .meta-grid .lbl { width: 18%; background: #f1f5f9; font-weight: bold; color: #334155; }
            .kpi-row { display: flex; gap: 8px; margin-bottom: 12px; }
            .kpi { flex: 1; border: 1px solid #cbd5e1; border-radius: 6px; padding: 8px; text-align: center; background: #f8fafc; }
            .kpi .k { font-size: 9px; color: #64748b; text-transform: uppercase; font-weight: bold; }
            .kpi .v { font-size: 15px; font-weight: bold; margin-top: 3px; }
            table.data { width: 100%; border-collapse: collapse; font-size: 10px; }
            table.data th { background: #0f766e; color: #ffffff; padding: 6px 5px; border: 1px solid #0f766e; text-align: left; }
            table.data th.c, table.data td.c { text-align: center; }
            table.data th.r, table.data td.r { text-align: right; }
            table.data td { padding: 5px; border: 1px solid #cbd5e1; }
            table.data tbody tr:nth-child(even) { background: #f8fafc; }
            table.data tfoot td { background: #e2e8f0; font-weight: bold; border: 1px solid #94a3b8; }
            .mono { font-family: monospace; }
            .badge { display: inline-block; padding: 2px 6px; border-radius: 4px; font-size: 9px; font-weight: bold; }
            .badge.ok { background: #d1fae5; color: #065f46; }
            .badge.warn { background: #fef3c7; color: #92400e; }
            .badge.err { background: #fee2e2; color: #991b1b; }
            .notes { margin-top: 10px; padding: 8px 10px; background: #f8fafc; border-left: 3px solid #0f766e; font-size: 10px; }
            .sig-table { width: 100%; border-collapse: collapse; margin-top: 28px; page-break-inside: avoid; }
            .sig-table td { width: 33.3%; text-align: center; vertical-align: top; padding: 0 12px; }
            .sig-title { font-weight: bold; font-size: 11px; margin-bottom: 52px; }
            .sig-line { border-top: 1px solid #334155; padding-top: 4px; font-size: 11px; font-weight: bold; }
            .sig-role { font-size: 9px; color: #64748b; }
            .footer { margin-top: 16px; font-size: 9px; color: #64748b; text-align: right; border-top: 1px solid #e2e8f0; padding-top: 6px; }
          </style>
        </head>
        <body>
          <div class="header">
            <div>
              <h1>BERITA ACARA STOK OPNAME</h1>
              <div class="sub">${esc(workspaceTitle)} &bull; Dicetak oleh ${esc(printedByEmail)}</div>
            </div>
            <div style="text-align:right;font-size:10px;color:#475569;">
              <div><strong>Tanggal Cetak:</strong> ${esc(printedAt)}</div>
              <div><strong>Status:</strong> ${esc(session.parsedStatus.label.uppercase())}</div>
            </div>
          </div>

          <table class="meta-grid">
            <tr>
              <td class="lbl">Judul Sesi</td>
              <td>${esc(session.title)}</td>
              <td class="lbl">Tanggal Opname</td>
              <td>${esc(session.sessionDate)}</td>
            </tr>
            <tr>
              <td class="lbl">Gudang / Area</td>
              <td>${esc(session.warehouse.ifBlank { "-" })}</td>
              <td class="lbl">Total Baris Input</td>
              <td>${entries.size} baris (${summaries.size} item unik)</td>
            </tr>
            <tr>
              <td class="lbl">PIC Counter</td>
              <td>${esc(session.picCounter)}</td>
              <td class="lbl">PIC Checker</td>
              <td>${esc(session.picChecker)}</td>
            </tr>
          </table>

          <div class="kpi-row">
            <div class="kpi"><div class="k">Item Unik</div><div class="v">${summaries.size}</div></div>
            <div class="kpi"><div class="k">Sesuai</div><div class="v" style="color:#065f46;">$matched</div></div>
            <div class="kpi"><div class="k">Selisih</div><div class="v" style="color:#92400e;">$variance</div></div>
            <div class="kpi"><div class="k">Temuan</div><div class="v" style="color:#b45309;">$unlisted</div></div>
            <div class="kpi"><div class="k">Total Selisih Qty</div><div class="v">${esc(QtyUtils.formatSignedQty(totalVar))}</div></div>
          </div>

          <table class="data">
            <thead>
              <tr>
                <th class="c" style="width:26px;">No</th>
                <th style="width:90px;">Item Code</th>
                <th>Description</th>
                <th class="c" style="width:38px;">U/M</th>
                <th style="width:62px;">Gudang</th>
                <th style="width:54px;">Location</th>
                <th style="width:78px;">Customer</th>
                <th class="r" style="width:48px;">Sistem</th>
                <th class="r" style="width:48px;">Aktual</th>
                <th class="r" style="width:48px;">Selisih</th>
                <th class="c" style="width:56px;">Status</th>
              </tr>
            </thead>
            <tbody>
              $rowsHtml
            </tbody>
            <tfoot>
              <tr>
                <td colspan="7" class="r">TOTAL PER ITEM UNIK</td>
                <td class="r mono">${esc(QtyUtils.formatQty(totalSys))}</td>
                <td class="r mono">${esc(QtyUtils.formatQty(totalAct))}</td>
                <td class="r mono">${esc(QtyUtils.formatSignedQty(totalVar))}</td>
                <td></td>
              </tr>
            </tfoot>
          </table>

          $notesHtml

          <table class="sig-table">
            <tr>
              <td>
                <div class="sig-title">Dihitung Oleh,</div>
                <div class="sig-line">${esc(session.picCounter)}</div>
                <div class="sig-role">PIC Counter</div>
              </td>
              <td>
                <div class="sig-title">Diperiksa Oleh,</div>
                <div class="sig-line">${esc(session.picChecker)}</div>
                <div class="sig-role">PIC Checker</div>
              </td>
              <td>
                <div class="sig-title">Mengetahui,</div>
                <div class="sig-line">(&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;)</div>
                <div class="sig-role">Admin / Kepala Gudang</div>
              </td>
            </tr>
          </table>

          <div class="footer">StokOpname v${esc(AppConfig.APP_VERSION)} &bull; Dokumen dihasilkan otomatis</div>
        </body>
        </html>
        """.trimIndent()
    }

    private fun esc(input: String): String = buildString(input.length) {
        for (ch in input) {
            when (ch) {
                '&' -> append("&amp;")
                '<' -> append("&lt;")
                '>' -> append("&gt;")
                '"' -> append("&quot;")
                '\'' -> append("&#39;")
                else -> append(ch)
            }
        }
    }
}
