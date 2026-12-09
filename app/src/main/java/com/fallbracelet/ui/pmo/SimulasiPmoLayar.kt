package com.fallbracelet.ui.pmo

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.fallbracelet.R
import com.fallbracelet.caregiver.Berdering
import com.fallbracelet.ui.pasien.JudulLayar
import com.fallbracelet.ui.pasien.KartuPasien
import com.fallbracelet.ui.pasien.PasienViewModel
import com.fallbracelet.ui.pasien.WarnaPasien
import kotlinx.coroutines.delay

/**
 * "Simulasi PMO" (demo mode): the PMO's dashboard ([KartuPasienPmo], the same card as PMO mode)
 * on the patient's tablet, filled from this tablet's records, so a demo without a relay or a
 * second phone still shows the report reaching the PMO. An unseen ESKALASI opens the PMO's alert
 * box; "Tandai dilihat" marks it seen by "PMO (demo)", and the patient side shows it.
 * Always labelled SIMULASI PMO: nothing here comes from a real PMO.
 */
@Composable
fun SimulasiPmoLayar(vm: PasienViewModel) {
    val pasien by vm.pasienPmoSimulasi.collectAsState()
    val sekarang by produceState(System.currentTimeMillis()) {
        while (true) {
            delay(30_000)
            value = System.currentTimeMillis()
        }
    }
    BackHandler { vm.tutupSimulasiPmo() }

    Scaffold(
        containerColor = WarnaPasien.Latar,
        topBar = {
            Box(
                Modifier.fillMaxWidth().background(WarnaPasien.Demo).statusBarsPadding().padding(vertical = 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(stringResource(R.string.spmo_pita), color = Color.White, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center)
            }
        },
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            Column(Modifier.widthIn(max = 760.dp).fillMaxSize().verticalScroll(rememberScrollState())) {
                JudulLayar(stringResource(R.string.pd_judul), stringResource(R.string.spmo_sub))
                Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    val p = pasien
                    if (p == null) {
                        KartuPasien { Text(stringResource(R.string.spmo_bukan_demo), color = WarnaPasien.Redup) }
                    } else {
                        KartuPasienPmo(p, sekarang, emptySet(), vm::tandaiDilihatSimulasi, vm::putuskanIzinDemo)
                    }
                    Text(stringResource(R.string.spmo_catatan), color = WarnaPasien.Redup, style = MaterialTheme.typography.bodySmall)
                    Button(onClick = vm::tutupSimulasiPmo, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.spmo_kembali))
                    }
                    Spacer(Modifier.height(16.dp))
                }
            }
        }
    }

    // The PMO's alert box, as in PMO mode: the oldest unseen ESKALASI not put aside with "Nanti".
    val p = pasien ?: return
    val terbuka = p.belumDilihat.sortedBy { it.receivedAt }.filter { it.id !in vm.nantiSimulasi }
    terbuka.firstOrNull()?.let { atas ->
        KotakKabar(Berdering(atas, p.nama), terbuka.size - 1, false, vm::tandaiDilihatSimulasi, vm::tundaSimulasi)
    }
}
