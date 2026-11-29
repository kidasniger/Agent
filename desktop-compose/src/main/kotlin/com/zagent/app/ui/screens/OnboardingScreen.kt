package com.zagent.app.ui.screens

import android.content.pm.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowForward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zagent.app.R
import com.zagent.app.ui.components.common.GlassCard
import com.zagent.app.ui.components.common.GradientButton
import com.zagent.app.ui.components.common.ModelChip
import com.zagent.app.ui.components.common.ZLogo
import com.zagent.app.ui.theme.Inter
import com.zagent.app.ui.theme.JetBrainsMono
import com.zagent.app.ui.theme.SpaceGrotesk
import com.zagent.app.ui.theme.ThemeMode
import com.zagent.app.ui.theme.Zcolors

// ─────────────────────────────────────────────────────────────────────────────
// MA69 — Onboarding repensé en 3 pages :
//   1. Bienvenue + choix du thème (clair / sombre / système) avec aperçu live
//   2. Clé API + modèle
//   3. Dossier de projet + essai de l'effet verre (interrupteur)
// Indicateur de pages minimaliste, bouton « Passer », transitions horizontales.
// ─────────────────────────────────────────────────────────────────────────────

@Composable
fun OnboardingScreen(
    currentModel: String,
    onModelSelected: (String) -> Unit,
    onFolderPicked: (android.net.Uri) -> Unit,
    onApiKeySaved: (cle: String, urlFournisseur: String) -> Unit,
    initialApiKey: String,
    onFinished: () -> Unit,
    initialThemeMode: ThemeMode = ThemeMode.SYSTEM,
    onThemeSelected: (ThemeMode) -> Unit = {},
    onGlassTrial: (Boolean) -> Unit = {},
    /** ux-003 — teste la clé (endpoint /models) ; Result avec la liste ou l'erreur. */
    testerCle: suspend (url: String, cle: String) -> Result<List<String>> = { _, _ -> Result.success(emptyList()) },
    /** ux-006 — crée le projet d'exemple et le sélectionne ; retourne son nom. */
    creerExemple: (() -> String)? = null
) {
    val c = Zcolors
    var page by remember { mutableStateOf(0) }
    var apiKeyDraft by remember { mutableStateOf(initialApiKey) }
    var showKey by remember { mutableStateOf(false) }
    // MàJ 101 — choix du fournisseur : z.ai, NVIDIA NIM ou passerelle personnalisée.
    var fournisseurChoisi by remember { mutableStateOf("zai") }
    var urlPerso by remember { mutableStateOf("") }
    var themeChoice by remember { mutableStateOf(initialThemeMode) }
    var glassTrial by remember { mutableStateOf(false) }

    // MA28 : demande de POST_NOTIFICATIONS à la dernière page d'onboarding —
    // c'est à ce moment que la notification de l'agent devient utile.
    val notifPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { }
    LaunchedEffect(page) {
        if (page == 2 && Build.VERSION.SDK_INT >= 33) {
            notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    val folderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) onFolderPicked(uri)
    }

    fun finish() = onFinished()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(c.bg)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
    ) {
        // Barre du haut : logo + Passer
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ZLogo(modifier = Modifier.size(26.dp))
            Spacer(Modifier.weight(1f))
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .clickable { finish() }
                    .padding(horizontal = 12.dp, vertical = 8.dp)
            ) {
                Text(
                    stringResource(R.string.action_passer),
                    color = c.text2,
                    style = TextStyle(fontFamily = Inter, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                )
            }
        }

        // Pages avec transition horizontale
        AnimatedContent(
            targetState = page,
            transitionSpec = {
                if (targetState > initialState) {
                    (slideInHorizontally { it } togetherWith slideOutHorizontally { -it })
                } else {
                    (slideInHorizontally { -it } togetherWith slideOutHorizontally { it })
                }
            },
            label = "onb"
        ) { p ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp)
            ) {
                Spacer(Modifier.height(12.dp))
                when (p) {
                    0 -> {
                        Text(
                            stringResource(R.string.onboarding_bienvenue),
                            style = TextStyle(fontFamily = SpaceGrotesk, fontWeight = FontWeight.Bold, fontSize = 27.sp, lineHeight = 34.sp),
                            color = c.text,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(10.dp))
                        Text(
                            stringResource(R.string.onboarding_intro),
                            style = TextStyle(fontFamily = Inter, fontSize = 14.5.sp, lineHeight = 22.sp),
                            color = c.text2,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(22.dp))
                        Text(
                            stringResource(R.string.onboarding_choisir_theme),
                            style = TextStyle(fontFamily = Inter, fontWeight = FontWeight.SemiBold, fontSize = 13.sp),
                            color = c.text3
                        )
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            ThemeOption("Système", themeChoice == ThemeMode.SYSTEM) {
                                themeChoice = ThemeMode.SYSTEM; onThemeSelected(ThemeMode.SYSTEM)
                            }
                            ThemeOption("Clair", themeChoice == ThemeMode.LIGHT) {
                                themeChoice = ThemeMode.LIGHT; onThemeSelected(ThemeMode.LIGHT)
                            }
                            ThemeOption("Sombre", themeChoice == ThemeMode.DARK) {
                                themeChoice = ThemeMode.DARK; onThemeSelected(ThemeMode.DARK)
                            }
                        }
                        Spacer(Modifier.height(14.dp))
                        ThemePreview()
                    }

                    1 -> {
                        Text(
                            stringResource(R.string.onboarding_cle),
                            style = TextStyle(fontFamily = SpaceGrotesk, fontWeight = FontWeight.Bold, fontSize = 27.sp, lineHeight = 34.sp),
                            color = c.text,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(10.dp))
                        Text(
                            stringResource(R.string.onboarding_fournisseur_note),
                            style = TextStyle(fontFamily = Inter, fontSize = 14.5.sp, lineHeight = 22.sp),
                            color = c.text2,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(18.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ModelChip("z.ai", fournisseurChoisi == "zai", onClick = { fournisseurChoisi = "zai" })
                            ModelChip("NVIDIA", fournisseurChoisi == "nvidia", onClick = { fournisseurChoisi = "nvidia" })
                            ModelChip("Autre", fournisseurChoisi == "autre", onClick = { fournisseurChoisi = "autre" })
                        }
                        Spacer(Modifier.height(12.dp))
                        GlassCard {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.Key, null, tint = c.cyan, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(10.dp))
                                Text(
                                    stringResource(R.string.settings_cle_api),
                                    style = TextStyle(fontFamily = Inter, fontWeight = FontWeight.SemiBold, fontSize = 14.sp),
                                    color = c.text,
                                    modifier = Modifier.weight(1f)
                                )
                                Icon(
                                    if (showKey) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                    "Afficher / masquer",
                                    tint = c.text2,
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .clickable { showKey = !showKey }
                                        .padding(6.dp)
                                        .size(18.dp)
                                )
                            }
                            Spacer(Modifier.height(10.dp))
                            TextField(
                                value = apiKeyDraft,
                                onValueChange = {
                                    apiKeyDraft = it
                                    // MàJ 101 — détection automatique du fournisseur
                                    if (it.trim().startsWith("nvapi-", ignoreCase = true)) fournisseurChoisi = "nvidia"
                                },
                                placeholder = {
                                    Text(
                                        when (fournisseurChoisi) {
                                            "nvidia" -> "nvapi-…"
                                            "autre" -> "clé de ta passerelle"
                                            else -> "sk-za…"
                                        },
                                        style = TextStyle(fontFamily = JetBrainsMono, fontSize = 13.sp), color = c.text3
                                    )
                                },
                                textStyle = TextStyle(fontFamily = JetBrainsMono, fontSize = 13.5.sp, color = c.text),
                                singleLine = true,
                                visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                                colors = TextFieldDefaults.colors(
                                    focusedContainerColor = Color.Transparent,
                                    unfocusedContainerColor = Color.Transparent,
                                    focusedIndicatorColor = c.cyan,
                                    unfocusedIndicatorColor = Color.Transparent,
                                    cursorColor = c.cyan
                                ),
                                modifier = Modifier.fillMaxWidth()
                            )
                            // ux-002 — lien direct « obtenir une clé » pour les
                            // nouveaux venus (ouvre le navigateur, rien n'est envoyé).
                            Spacer(Modifier.height(8.dp))
                            val lienCle = when (fournisseurChoisi) {
                                "nvidia" -> "https://build.nvidia.com/"
                                else -> "https://console.z.ai/"
                            }
                            val uriHandlerCle = LocalUriHandler.current
                            Text(
                                when (fournisseurChoisi) {
                                    "nvidia" -> "Obtenir une clé sur build.nvidia.com (gratuit) →"
                                    else -> "Obtenir une clé sur console.z.ai →"
                                },
                                style = TextStyle(fontFamily = Inter, fontWeight = FontWeight.SemiBold, fontSize = 12.5.sp),
                                color = c.cyan,
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .clickable { uriHandlerCle.openUri(lienCle) }
                                    .padding(horizontal = 4.dp, vertical = 4.dp)
                            )
                            if (fournisseurChoisi == "autre") {
                                Spacer(Modifier.height(10.dp))
                                TextField(
                                    value = urlPerso,
                                    onValueChange = { urlPerso = it },
                                    placeholder = { Text("https://…/v1/chat/completions", style = TextStyle(fontFamily = JetBrainsMono, fontSize = 12.sp), color = c.text3) },
                                    textStyle = TextStyle(fontFamily = JetBrainsMono, fontSize = 13.sp, color = c.text),
                                    singleLine = true,
                                    colors = TextFieldDefaults.colors(
                                        focusedContainerColor = Color.Transparent,
                                        unfocusedContainerColor = Color.Transparent,
                                        focusedIndicatorColor = c.cyan,
                                        unfocusedIndicatorColor = Color.Transparent,
                                        cursorColor = c.cyan
                                    ),
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                            // ux-003 — « Tester la clé » : résultat clair sans
                            // quitter l'écran (jamais la clé dans le message).
                            Spacer(Modifier.height(12.dp))
                            var testEnCours by remember { mutableStateOf(false) }
                            var testResultat by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
                            val porteeTest = rememberCoroutineScope()
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    if (testEnCours) "Test en cours…" else "Tester la clé",
                                    style = TextStyle(fontFamily = Inter, fontWeight = FontWeight.SemiBold, fontSize = 12.5.sp),
                                    color = c.cyan,
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .clickable(enabled = !testEnCours && apiKeyDraft.isNotBlank()) {
                                            porteeTest.launch {
                                                testEnCours = true
                                                testResultat = null
                                                val urlTest = when (fournisseurChoisi) {
                                                    "nvidia" -> "https://integrate.api.nvidia.com/v1"
                                                    "autre" -> urlPerso.trim()
                                                    else -> "https://api.z.ai/api/paas/v4"
                                                }
                                                val res = testerCle(urlTest, apiKeyDraft.trim())
                                                testEnCours = false
                                                testResultat = res.fold(
                                                    onSuccess = { n -> true to "Clé valide — ${n.size} modèle(s) accessibles" },
                                                    onFailure = { e -> false to (e.message ?: "Connexion impossible").take(120) }
                                                )
                                            }
                                        }
                                        .padding(horizontal = 10.dp, vertical = 6.dp)
                                )
                                Spacer(Modifier.width(10.dp))
                                testResultat?.let { (ok, msg) ->
                                    Text(
                                        if (ok) "✓ $msg" else "✗ $msg",
                                        style = TextStyle(fontFamily = Inter, fontSize = 11.5.sp),
                                        color = if (ok) c.green else c.red,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.height(16.dp))
                        Text(
                            stringResource(R.string.templates_modele_depart),
                            style = TextStyle(fontFamily = Inter, fontWeight = FontWeight.SemiBold, fontSize = 13.sp),
                            color = c.text3
                        )
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ModelChip(
                                "glm-4.5-flash",
                                currentModel == "glm-4.5-flash",
                                onClick = { onModelSelected("glm-4.5-flash") }
                            )
                            ModelChip(
                                "glm-4.7-flash",
                                currentModel == "glm-4.7-flash",
                                onClick = { onModelSelected("glm-4.7-flash") }
                            )
                        }
                    }

                    else -> {
                        Text(
                            stringResource(R.string.onboarding_dossier),
                            style = TextStyle(fontFamily = SpaceGrotesk, fontWeight = FontWeight.Bold, fontSize = 27.sp, lineHeight = 34.sp),
                            color = c.text,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(10.dp))
                        Text(
                            stringResource(R.string.onboarding_acces_note),
                            style = TextStyle(fontFamily = Inter, fontSize = 14.5.sp, lineHeight = 22.sp),
                            color = c.text2,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(20.dp))
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .background(c.surface2)
                                .border(1.dp, c.border2, RoundedCornerShape(16.dp))
                                .clickable { folderLauncher.launch(null) }
                                .padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Default.FolderOpen, null, tint = c.cyan, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(12.dp))
                            Text(
                                stringResource(R.string.ui_choisir_dossier),
                                style = TextStyle(fontFamily = Inter, fontWeight = FontWeight.SemiBold, fontSize = 14.sp),
                                color = c.text
                            )
                        }
                        if (creerExemple != null) {
                            Spacer(Modifier.height(10.dp))
                            // ux-006 — projet d'exemple prérempli, prêt à éditer.
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(c.surface2)
                                    .border(1.dp, c.border2, RoundedCornerShape(16.dp))
                                    .clickable { creerExemple.invoke() }
                                    .padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Default.Add, null, tint = c.green, modifier = Modifier.size(20.dp))
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        stringResource(R.string.onboarding_projet_exemple),
                                        style = TextStyle(fontFamily = Inter, fontWeight = FontWeight.SemiBold, fontSize = 14.sp),
                                        color = c.text
                                    )
                                    Text(
                                        stringResource(R.string.onboarding_exemple_desc),
                                        style = TextStyle(fontFamily = Inter, fontSize = 11.5.sp),
                                        color = c.text2
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.height(18.dp))
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .background(c.surface)
                                .border(1.dp, c.border, RoundedCornerShape(16.dp))
                                .clickable {
                                    glassTrial = !glassTrial
                                    onGlassTrial(glassTrial)
                                }
                                .padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Default.Palette, null, tint = c.violet, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    stringResource(R.string.onboarding_essayer_verre),
                                    style = TextStyle(fontFamily = Inter, fontWeight = FontWeight.SemiBold, fontSize = 14.sp),
                                    color = c.text
                                )
                                Text(
                                    stringResource(R.string.glass_desc_long),
                                    style = TextStyle(fontFamily = Inter, fontSize = 12.sp),
                                    color = c.text2
                                )
                            }
                            Box(
                                Modifier
                                    .size(20.dp)
                                    .clip(CircleShape)
                                    .background(if (glassTrial) c.cyan else c.surface3)
                                    .border(1.dp, if (glassTrial) c.cyan else c.border2, CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                if (glassTrial) {
                                    Icon(Icons.Default.Check, null, tint = c.onGrad, modifier = Modifier.size(13.dp))
                                }
                            }
                        }
                    }
                }

                // Indicateur de pages minimaliste
                Spacer(Modifier.height(26.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    repeat(3) { i ->
                        val active = i == page
                        Box(
                            Modifier
                                .size(width = if (active) 26.dp else 8.dp, height = 8.dp)
                                .clip(RoundedCornerShape(50))
                                .then(if (active) Modifier.background(c.gradBtn) else Modifier.background(c.surface3))
                        )
                    }
                }

                // Boutons principaux
                Spacer(Modifier.height(16.dp))
                GradientButton(
                    text = if (page < 2) "Continuer" else "Commencer",
                    onClick = {
                        if (page < 2) {
                            page++
                        } else {
                            if (apiKeyDraft.isNotBlank()) {
                                // MàJ 101 — la clé rejoint le bon fournisseur avec son URL.
                                val url = when (fournisseurChoisi) {
                                    "nvidia" -> "https://integrate.api.nvidia.com/v1/chat/completions"
                                    "autre" -> urlPerso.trim()
                                    else -> "https://api.z.ai/api/paas/v4/chat/completions"
                                }
                                if (fournisseurChoisi != "autre" || url.isNotBlank()) {
                                    onApiKeySaved(apiKeyDraft.trim(), url)
                                }
                            }
                            finish()
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 24.dp),
                    leading = {
                        Icon(
                            if (page < 2) Icons.Default.ArrowForward else Icons.Default.Check,
                            contentDescription = null,
                            tint = c.onGrad,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                )
            }
        }
    }
}

/** Option de thème : chip égale avec l'état sélectionné marqué. */
@Composable
private fun ThemeOption(label: String, selected: Boolean, onClick: () -> Unit) {
    val c = Zcolors
    Row(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(if (selected) c.cyanBg else c.surface2)
            .border(1.dp, if (selected) c.cyan else c.border2, RoundedCornerShape(50))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (selected) {
            Icon(Icons.Default.Check, null, tint = c.cyan, modifier = Modifier.size(13.dp))
            Spacer(Modifier.width(5.dp))
        }
        Text(
            label,
            style = TextStyle(
                fontFamily = Inter,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                fontSize = 13.sp
            ),
            color = if (selected) c.cyan else c.text2
        )
    }
}

/** Aperçu live : une mini-carte de chat dessinée avec la palette active (MA69). */
@Composable
private fun ThemePreview() {
    val c = Zcolors
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(c.bg2)
            .border(1.dp, c.border, RoundedCornerShape(20.dp))
            .padding(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(26.dp)
                    .clip(CircleShape)
                    .background(c.gradBtn)
            )
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Box(
                    Modifier
                        .fillMaxWidth(0.85f)
                        .height(9.dp)
                        .clip(RoundedCornerShape(50))
                        .background(c.surface3)
                )
                Spacer(Modifier.height(6.dp))
                Box(
                    Modifier
                        .fillMaxWidth(0.55f)
                        .height(9.dp)
                        .clip(RoundedCornerShape(50))
                        .background(c.surface2)
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        Box(
            Modifier
                .fillMaxWidth(0.7f)
                .clip(RoundedCornerShape(14.dp))
                .background(c.cyanBg)
                .padding(12.dp)
        ) {
            Text(
                stringResource(R.string.chat_modifie_fichier),
                style = TextStyle(fontFamily = Inter, fontSize = 12.sp),
                color = c.text
            )
        }
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            Box(
                Modifier
                    .clip(RoundedCornerShape(14.dp))
                    .background(c.gradBtn)
                    .padding(horizontal = 16.dp, vertical = 9.dp)
            ) {
                Text(
                    stringResource(R.string.action_envoyer),
                    style = TextStyle(fontFamily = Inter, fontWeight = FontWeight.SemiBold, fontSize = 12.sp),
                    color = c.onGrad
                )
            }
        }
    }
}