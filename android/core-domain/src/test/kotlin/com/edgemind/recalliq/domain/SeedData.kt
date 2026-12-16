package com.edgemind.recalliq.domain

import com.edgemind.recalliq.domain.model.SourceKind

// Generated from prototype-web/web/samples/seed.json (the Round 1 sample items).
data class Seed(val id: String, val source: SourceKind, val savedAt: String, val text: String)

val SEED = listOf(
    Seed("ac-bill", SourceKind.PHOTO, "2026-04-14", "SRI BALAJI ELECTRONICS\nKPHB Colony, Hyderabad 500072\nTAX INVOICE\nInvoice No: SBE-1184 Date: 14-Apr-2026\nCustomer: Arjun Rao\nPolarix 1.5 Ton 5 Star Split AC\nInverter Air Conditioner\nModel: PX-185NV\nPrice Rs. 36,432\nGST 18% Rs. 6,558\nTotal Paid Rs. 42,990\nWARRANTY CARD\nProduct warranty: 1 year\nCompressor warranty: 10 years\nWarranty valid till: 13-Apr-2027\nKeep this bill for warranty claims"),
    Seed("upi-receipt", SourceKind.SCREENSHOT, "2026-12-12", "Payment Successful\nPaid to\nLakshmi Kirana Store\n1,840\nRupees One Thousand Eight Hundred Forty Only\nDate 12 Dec 2026, 7:42 PM\nUPI Ref No 634600018402\nNote Monthly groceries\nFrom Arjun Rao"),
    Seed("flight-pnr", SourceKind.SCREENSHOT, "2026-12-08", "SkyBharat\nPNR\nSB4KRT\nHyderabad to Bengaluru\nFlight SB 2174\nDate 25 Dec 2026\nDeparture 6:45 AM\nArrival 8:00 AM\nPassenger Arjun Rao\nSeat 14C\nWeb check-in opens 48 hours before departure"),
    Seed("wifi-password", SourceKind.PHOTO, "2026-12-05", "Filter Kaapi Cafe\nFree Wi-Fi for guests\nNetwork\nFilterKaapi-Guest\nPassword\nkaapi@2026\nEnjoy your coffee!"),
    Seed("business-card", SourceKind.PHOTO, "2026-11-28", "Priya Nair\n\nProduct Manager\n\nNilgiri Robotics\n\nPhone: +91 98765 43210\nEmail: priya@nilgiri.example\nIndiranagar, Bengaluru 560038"),
)
