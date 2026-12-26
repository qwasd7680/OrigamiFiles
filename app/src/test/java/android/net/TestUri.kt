package android.net

import android.os.Parcel

internal class TestUri(private val raw: String) : Uri() {
    override fun isHierarchical(): Boolean = true
    override fun isRelative(): Boolean = false
    override fun getScheme(): String = raw.substringBefore("://", "cache")
    override fun getSchemeSpecificPart(): String = raw.substringAfter(':', raw)
    override fun getEncodedSchemeSpecificPart(): String = schemeSpecificPart
    override fun getAuthority(): String = "track"
    override fun getEncodedAuthority(): String = "track"
    override fun getUserInfo(): String? = null
    override fun getEncodedUserInfo(): String? = null
    override fun getHost(): String = "track"
    override fun getPort(): Int = -1
    override fun getPath(): String = raw.substringAfter("://", raw).substringAfter('/', raw)
    override fun getEncodedPath(): String = path
    override fun getQuery(): String? = null
    override fun getEncodedQuery(): String? = null
    override fun getFragment(): String? = null
    override fun getEncodedFragment(): String? = null
    override fun getPathSegments(): List<String> = path.split('/').filter { it.isNotEmpty() }
    override fun getLastPathSegment(): String? = pathSegments.lastOrNull()
    override fun buildUpon(): Builder = throw UnsupportedOperationException()
    override fun toString(): String = raw
    override fun equals(other: Any?): Boolean = other is TestUri && raw == other.raw
    override fun hashCode(): Int = raw.hashCode()
    override fun describeContents(): Int = 0
    override fun writeToParcel(dest: Parcel, flags: Int) = Unit
}
