package com.example.core.sources

data class CountryIptvEntry(
    val isoCode: String,
    val name: String,
    val flag: String
) {
    val m3uUrl: String
        get() = "https://iptv-org.github.io/iptv/countries/${isoCode.lowercase()}.m3u"
}

/**
 * Curated directory of public free-to-air country playlists from iptv-org.
 * Users can toggle any country on/off in Live TV -> Free channels by country.
 */
object IptvCountriesDirectory {
    val countries: List<CountryIptvEntry> = listOf(
        CountryIptvEntry("my", "Malaysia", "🇲🇾"),
        CountryIptvEntry("sg", "Singapore", "🇸🇬"),
        CountryIptvEntry("in", "India", "🇮🇳"),
        CountryIptvEntry("us", "United States", "🇺🇸"),
        CountryIptvEntry("gb", "United Kingdom", "🇬🇧"),
        CountryIptvEntry("jp", "Japan", "🇯🇵"),
        CountryIptvEntry("kr", "South Korea", "🇰🇷"),
        CountryIptvEntry("ph", "Philippines", "🇵🇭"),
        CountryIptvEntry("id", "Indonesia", "🇮🇩"),
        CountryIptvEntry("th", "Thailand", "🇹🇭"),
        CountryIptvEntry("au", "Australia", "🇦🇺"),
        CountryIptvEntry("ca", "Canada", "🇨🇦"),
        CountryIptvEntry("af", "Afghanistan", "🇦🇫"),
        CountryIptvEntry("al", "Albania", "🇦🇱"),
        CountryIptvEntry("dz", "Algeria", "🇩🇿"),
        CountryIptvEntry("as", "American Samoa", "🇦🇸"),
        CountryIptvEntry("ad", "Andorra", "🇦🇩"),
        CountryIptvEntry("ao", "Angola", "🇦🇴"),
        CountryIptvEntry("ar", "Argentina", "🇦🇷"),
        CountryIptvEntry("at", "Austria", "🇦🇹"),
        CountryIptvEntry("bd", "Bangladesh", "🇧🇩"),
        CountryIptvEntry("be", "Belgium", "🇧🇪"),
        CountryIptvEntry("br", "Brazil", "🇧🇷"),
        CountryIptvEntry("cl", "Chile", "🇨🇱"),
        CountryIptvEntry("cn", "China", "🇨🇳"),
        CountryIptvEntry("co", "Colombia", "🇨🇴"),
        CountryIptvEntry("de", "Germany", "🇩🇪"),
        CountryIptvEntry("eg", "Egypt", "🇪🇬"),
        CountryIptvEntry("es", "Spain", "🇪🇸"),
        CountryIptvEntry("fr", "France", "🇫🇷"),
        CountryIptvEntry("gr", "Greece", "🇬🇷"),
        CountryIptvEntry("hk", "Hong Kong", "🇭🇰"),
        CountryIptvEntry("ie", "Ireland", "🇮🇪"),
        CountryIptvEntry("it", "Italy", "🇮🇹"),
        CountryIptvEntry("mx", "Mexico", "🇲🇽"),
        CountryIptvEntry("nl", "Netherlands", "🇳🇱"),
        CountryIptvEntry("nz", "New Zealand", "🇳🇿"),
        CountryIptvEntry("pk", "Pakistan", "🇵🇰"),
        CountryIptvEntry("pl", "Poland", "🇵🇱"),
        CountryIptvEntry("pt", "Portugal", "🇵🇹"),
        CountryIptvEntry("sa", "Saudi Arabia", "🇸🇦"),
        CountryIptvEntry("se", "Sweden", "🇸🇪"),
        CountryIptvEntry("ch", "Switzerland", "🇨🇭"),
        CountryIptvEntry("tw", "Taiwan", "🇹🇼"),
        CountryIptvEntry("tr", "Turkey", "🇹🇷"),
        CountryIptvEntry("ae", "United Arab Emirates", "🇦🇪"),
        CountryIptvEntry("vn", "Vietnam", "🇻🇳"),
        CountryIptvEntry("za", "South Africa", "🇿🇦")
    )
}
