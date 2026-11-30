package br.com.finsense.android.designsystem

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.ui.graphics.vector.ImageVector

object SymbolIconMapper {
    fun resolve(symbolName: String?): ImageVector = when (symbolName?.trim()?.lowercase()) {
        "building.columns.fill", "building.2.fill" -> Icons.Rounded.AccountBalance
        "creditcard.fill", "creditcard" -> Icons.Rounded.CreditCard
        "creditcard.trianglebadge.exclamationmark" -> Icons.Rounded.ReportProblem
        "flame.fill" -> Icons.Rounded.LocalFireDepartment
        "banknote.fill" -> Icons.Rounded.Payments
        "xmark.square.fill" -> Icons.Rounded.AccountBalanceWallet
        "globe.americas.fill" -> Icons.Rounded.Public
        "circle.hexagongrid.fill" -> Icons.Rounded.Hexagon
        "chart.bar.xaxis" -> Icons.Rounded.BarChart
        "hands.sparkles.fill", "sparkles" -> Icons.Rounded.AutoAwesome
        "qrcode.viewfinder" -> Icons.Rounded.QrCode2
        "chart.line.uptrend.xyaxis", "chart.line.uptrend.xyaxis.circle.fill" -> Icons.Rounded.TrendingUp
        "leaf.fill" -> Icons.Rounded.Eco
        "triangle.fill" -> Icons.Rounded.ChangeHistory
        "shield.fill", "checkmark.shield.fill", "shield.lefthalf.filled", "shield.checkered" -> Icons.Rounded.VerifiedUser
        "exclamationmark.shield.fill" -> Icons.Rounded.GppMaybe
        "wallet.pass.fill" -> Icons.Rounded.Wallet
        "cart.fill" -> Icons.Rounded.ShoppingCart
        "fork.knife" -> Icons.Rounded.Restaurant
        "house.fill", "house.and.flag.fill" -> Icons.Rounded.Home
        "bolt.fill" -> Icons.Rounded.Bolt
        "wifi" -> Icons.Rounded.Wifi
        "bus.fill" -> Icons.Rounded.DirectionsBus
        "fuelpump.fill" -> Icons.Rounded.LocalGasStation
        "gamecontroller.fill" -> Icons.Rounded.SportsEsports
        "bag.fill" -> Icons.Rounded.ShoppingBag
        "pawprint.fill" -> Icons.Rounded.Pets
        "graduationcap.fill" -> Icons.Rounded.School
        "cross.case.fill" -> Icons.Rounded.LocalHospital
        "scissors" -> Icons.Rounded.ContentCut
        "ellipsis.circle.fill" -> Icons.Rounded.MoreHoriz
        "arrow.down.left.circle.fill", "arrow.down.circle.fill" -> Icons.Rounded.ArrowCircleDown
        "arrow.up.right.circle.fill" -> Icons.Rounded.ArrowCircleUp
        "arrow.uturn.backward.circle.fill", "arrow.counterclockwise.circle.fill" -> Icons.Rounded.Restore
        "plus.circle.fill", "plus" -> Icons.Rounded.AddCircle
        "gift.fill" -> Icons.Rounded.CardGiftcard
        "airplane" -> Icons.Rounded.Flight
        "tag.fill", "folder.fill" -> Icons.Rounded.Sell
        "shippingbox.fill" -> Icons.Rounded.Inventory2
        "tray.fill", "tray.full.fill" -> Icons.Rounded.Inbox
        "square.grid.2x2.fill" -> Icons.Rounded.GridView
        "checkmark.seal.fill", "checkmark.circle.fill" -> Icons.Rounded.CheckCircle
        "exclamationmark.triangle.fill" -> Icons.Rounded.Warning
        "exclamationmark.circle.fill" -> Icons.Rounded.Error
        "clock.fill", "hourglass" -> Icons.Rounded.Schedule
        "doc.text.below.ecg.fill" -> Icons.Rounded.Description
        else -> Icons.Rounded.Sell
    }

    val categoryIcons: List<String> = listOf(
        "cart.fill", "fork.knife", "house.fill", "bolt.fill", "wifi",
        "bus.fill", "fuelpump.fill", "gamecontroller.fill", "bag.fill", "pawprint.fill",
        "graduationcap.fill", "cross.case.fill", "scissors", "creditcard.fill", "banknote.fill",
        "chart.line.uptrend.xyaxis", "checkmark.shield.fill", "sparkles", "gift.fill", "airplane"
    )

    val categoryPaletteHex: List<String> = listOf(
        "#F97316", "#EF4444", "#6366F1", "#EAB308", "#06B6D4",
        "#3B82F6", "#0EA5E9", "#A855F7", "#EC4899", "#84CC16",
        "#8B5CF6", "#14B8A6", "#10B981", "#F43F5E", "#DC2626"
    )
}
