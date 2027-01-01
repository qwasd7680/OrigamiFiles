package com.origami.files.data.ipa

import com.origami.files.data.ApkCertificateInfo
import org.bouncycastle.asn1.ASN1OctetString
import org.bouncycastle.asn1.pkcs.ContentInfo
import org.bouncycastle.asn1.pkcs.PKCSObjectIdentifiers
import org.bouncycastle.asn1.pkcs.SignedData

internal sealed interface ProvisioningProfile {
    data object Missing : ProvisioningProfile
    data object Unreadable : ProvisioningProfile
    data class Contents(
        val name: String?,
        val team: String?,
        val teamId: String?,
        val applicationId: String?,
        val uuid: String?,
        val created: String?,
        val expires: String?,
        val xml: String,
        val developerCertificates: List<ApkCertificateInfo> = emptyList(),
    ) : ProvisioningProfile
}

// Both the embedded profile and the executable's signature use CMS SignedData.
// Decoding these containers does not authenticate the signer.
internal fun readSignedData(bytes: ByteArray): SignedData {
    val envelope = ContentInfo.getInstance(bytes)
    require(envelope.contentType == PKCSObjectIdentifiers.signedData)
    return requireNotNull(SignedData.getInstance(envelope.content))
}

internal fun readProfile(bytes: ByteArray): ProvisioningProfile.Contents {
    val payload = if (bytes.first().toInt() == 0x30) {
        val info = readSignedData(bytes).contentInfo
        require(info.contentType == PKCSObjectIdentifiers.data)
        ASN1OctetString.getInstance(info.content).octets
    } else {
        bytes // Some archives include a plain XML profile.
    }
    val xml = payload.decodeToString().removePrefix("\uFEFF")
    val fields = readXmlPlist(xml)
    val teamId = (fields["TeamIdentifier"] as? List<*>)?.firstOrNull() as? String
    val entitlements = fields["Entitlements"] as? Map<*, *>
    return ProvisioningProfile.Contents(
        name = fields["Name"] as? String,
        team = fields["TeamName"] as? String,
        teamId = teamId ?: fields["TeamIdentifier"] as? String,
        applicationId = entitlements?.get("application-identifier") as? String,
        uuid = fields["UUID"] as? String,
        created = fields["CreationDate"] as? String,
        expires = fields["ExpirationDate"] as? String,
        xml = xml,
        developerCertificates = readDeveloperCertificates(fields["DeveloperCertificates"] as? List<*>),
    )
}
