package io.github.ricardosrizzatti.obdtelemetria.feature.commlab

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import io.github.ricardosrizzatti.obdtelemetria.R

/** Ponto de entrada do Comm Lab; as telas entram nas fases US1–US6. */
@Composable
fun CommLabNavHost(modifier: Modifier = Modifier) {
    Box(modifier = modifier.fillMaxSize().safeDrawingPadding(), contentAlignment = Alignment.Center) {
        Text(stringResource(R.string.nav_commlab))
    }
}
