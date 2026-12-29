package zed.rainxch.details.presentation.components.sections

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.jetbrains.compose.resources.stringResource
import zed.rainxch.core.presentation.components.text.KomiText
import zed.rainxch.core.presentation.components.text.KomiTextRole
import zed.rainxch.core.presentation.locals.LocalPersonality
import zed.rainxch.details.presentation.DetailsState
import zed.rainxch.details.presentation.model.LogResult
import zed.rainxch.details.presentation.utils.asText
import zed.rainxch.githubstore.core.presentation.res.*

fun LazyListScope.logs(
    state: DetailsState,
    topPadding: Dp = 0.dp,
) {
    item(key = "install_logs") {
        val colors = LocalPersonality.current.colors
        Column(
            modifier = Modifier.fillMaxWidth().padding(top = topPadding),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            KomiText(
                text = stringResource(Res.string.install_logs),
                role = KomiTextRole.CardTitle,
                color = colors.onBackground,
            )
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                state.installLogs.forEach { log ->
                    KomiText(
                        text = "> ${log.result.asText()}: ${log.assetName}",
                        role = KomiTextRole.Mono,
                        color =
                            if (log.result is LogResult.Error) {
                                colors.error
                            } else {
                                colors.outline
                            },
                    )
                }
            }
        }
    }
}
