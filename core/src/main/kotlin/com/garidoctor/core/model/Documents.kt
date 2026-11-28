package com.garidoctor.core.model

import kotlinx.serialization.Serializable

/** Vehicle papers, named generically so they fit any country (the enum names are stored and never change). */
@Serializable
enum class DocumentType(val label: L10n) {
    REGISTRATION(L10n("Registration", "রেজিস্ট্রেশন (ব্লু বুক / স্মার্ট কার্ড)")),
    FITNESS(L10n("Inspection / roadworthiness (MOT, fitness)", "ফিটনেস সার্টিফিকেট")),
    TAX_TOKEN(L10n("Road tax", "ট্যাক্স টোকেন")),
    INSURANCE(L10n("Insurance", "ইন্স্যুরেন্স")),
    DRIVING_LICENCE(L10n("Driving licence", "ড্রাইভিং লাইসেন্স")),
    ROUTE_PERMIT(L10n("Commercial / route permit", "রুট পারমিট")),
    CNG_CYLINDER_RETEST(L10n("Gas cylinder inspection (CNG/LPG)", "সিএনজি সিলিন্ডার রিটেস্ট")),
}

data class VehicleDocument(
    val type: DocumentType,
    val expiryEpochDay: Long,
    val number: String? = null,
)
