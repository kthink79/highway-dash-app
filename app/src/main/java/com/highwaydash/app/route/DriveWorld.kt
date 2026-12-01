package com.highwaydash.app.route

/** v0.7.0: 검색 국가 필터 한 칸. [code] 가 null 이면 전 세계(국가 무관) 검색이다. */
data class CountryFilter(val code: String?, val name: String, val flag: String) {
    val label: String get() = if (flag.isBlank()) name else "$flag $name"
}

/** v0.7.0: 해외 인기 드라이브 명소 프리셋 코스. 탭하면 출발·도착이 한 번에 정해진다. */
data class DriveSpot(
    val name: String,
    val country: String,
    val countryCode: String,
    val note: String,
    val from: Place,
    val to: Place,
) {
    val label: String get() = "$country · $name"
}

/**
 * 전 세계 경로 검색용 국가 목록과 해외 드라이브 명소.
 *
 * 좌표는 모두 실제 도로 위 도시·명소의 대표 지점이라, OSRM 이 실도로 경로를 만들어 준다.
 */
object DriveWorld {

    val allCountries = CountryFilter(null, "전 세계", "🌏")

    val countries: List<CountryFilter> = listOf(
        CountryFilter("KR", "대한민국", "🇰🇷"),
        CountryFilter("JP", "일본", "🇯🇵"),
        CountryFilter("US", "미국", "🇺🇸"),
        CountryFilter("CA", "캐나다", "🇨🇦"),
        CountryFilter("GB", "영국", "🇬🇧"),
        CountryFilter("FR", "프랑스", "🇫🇷"),
        CountryFilter("IT", "이탈리아", "🇮🇹"),
        CountryFilter("ES", "스페인", "🇪🇸"),
        CountryFilter("DE", "독일", "🇩🇪"),
        CountryFilter("CH", "스위스", "🇨🇭"),
        CountryFilter("AT", "오스트리아", "🇦🇹"),
        CountryFilter("NO", "노르웨이", "🇳🇴"),
        CountryFilter("IS", "아이슬란드", "🇮🇸"),
        CountryFilter("NZ", "뉴질랜드", "🇳🇿"),
        CountryFilter("AU", "호주", "🇦🇺"),
        CountryFilter("TW", "대만", "🇹🇼"),
        CountryFilter("CN", "중국", "🇨🇳"),
        CountryFilter("TH", "태국", "🇹🇭"),
        CountryFilter("VN", "베트남", "🇻🇳"),
        CountryFilter("AE", "아랍에미리트", "🇦🇪"),
        CountryFilter("ZA", "남아프리카공화국", "🇿🇦"),
    )

    /** 국가 코드로 국가 이름을 찾는다(결과 목록 표시용). */
    fun countryName(code: String?): String =
        countries.firstOrNull { it.code.equals(code, ignoreCase = true) }?.name.orEmpty()

    val spots: List<DriveSpot> = listOf(
        DriveSpot(
            name = "아말피 해안도로",
            country = "이탈리아", countryCode = "IT",
            note = "지중해 절벽을 따라 굽이치는 SS163",
            from = Place("소렌토", 40.6263, 14.3758, "캄파니아", "이탈리아"),
            to = Place("살레르노", 40.6824, 14.7681, "캄파니아", "이탈리아"),
        ),
        DriveSpot(
            name = "그로스글록너 알프스 도로",
            country = "오스트리아", countryCode = "AT",
            note = "빙하 아래 36개 헤어핀, 해발 2,504m",
            from = Place("푸슈 암 제", 47.2010, 12.8250, "잘츠부르크", "오스트리아"),
            to = Place("하일리겐블루트", 46.9390, 12.8430, "케른텐", "오스트리아"),
        ),
        DriveSpot(
            name = "트롤스티겐",
            country = "노르웨이", countryCode = "NO",
            note = "11개의 급커브와 폭포가 보이는 산악 도로",
            from = Place("온달스네스", 62.5675, 7.6870, "뫼레오그롬스달", "노르웨이"),
            to = Place("발달", 62.2980, 7.3630, "뫼레오그롬스달", "노르웨이"),
        ),
        DriveSpot(
            name = "퍼시픽 코스트 하이웨이",
            country = "미국", countryCode = "US",
            note = "태평양 절벽을 끼고 도는 1번 국도",
            from = Place("몬터레이", 36.6002, -121.8947, "캘리포니아", "미국"),
            to = Place("빅서", 36.2704, -121.8081, "캘리포니아", "미국"),
        ),
        DriveSpot(
            name = "루트 66 사막 구간",
            country = "미국", countryCode = "US",
            note = "사막 한가운데로 곧게 뻗은 옛 66번 국도",
            from = Place("셀리그먼", 35.3256, -114.0530, "애리조나", "미국"),
            to = Place("윌리엄스", 35.2494, -112.1909, "애리조나", "미국"),
        ),
        DriveSpot(
            name = "이로하자카",
            country = "일본", countryCode = "JP",
            note = "닛코 산중턱의 48개 헤어핀",
            from = Place("닛코", 36.7410, 139.6000, "도치기", "일본"),
            to = Place("주젠지 호수", 36.7270, 139.4980, "도치기", "일본"),
        ),
        DriveSpot(
            name = "오키나와 331호선",
            country = "일본", countryCode = "JP",
            note = "에메랄드빛 바다를 옆에 두고 달리는 남부 해안선",
            from = Place("나하", 26.2124, 127.6809, "오키나와", "일본"),
            to = Place("가얀 곶", 26.0830, 127.6830, "오키나와", "일본"),
        ),
        DriveSpot(
            name = "아이슬란드 남부 링로드",
            country = "아이슬란드", countryCode = "IS",
            note = "빙하·화산·검은 모래 해변을 지나는 1번 국도",
            from = Place("레이캬비크", 64.1466, -21.9426, "수도권", "아이슬란드"),
            to = Place("비크", 63.4194, -19.0064, "남부", "아이슬란드"),
        ),
        DriveSpot(
            name = "밀포드 사운드",
            country = "뉴질랜드", countryCode = "NZ",
            note = "피오르드 절벽으로 들어가는 산악 협곡 도로",
            from = Place("퀸스타운", -45.0312, 168.6626, "오타고", "뉴질랜드"),
            to = Place("밀포드 사운드", -44.6717, 167.9256, "사우스랜드", "뉴질랜드"),
        ),
        DriveSpot(
            name = "그린델발트 알프스",
            country = "스위스", countryCode = "CH",
            note = "융프라우 아래 초록 계곡과 톱니 능선",
            from = Place("루체른", 47.0502, 8.3093, "루체른", "스위스"),
            to = Place("그린델발트", 46.6242, 8.0420, "베른", "스위스"),
        ),
        DriveSpot(
            name = "노스 코스트 500",
            country = "영국", countryCode = "GB",
            note = "스코틀랜드 하이랜드 해안을 도는 830km",
            from = Place("인버네스", 57.4778, -4.2247, "스코틀랜드", "영국"),
            to = Place("얼라풀", 57.8956, -5.1610, "스코틀랜드", "영국"),
        ),
        DriveSpot(
            name = "하나 로드",
            country = "미국", countryCode = "US",
            note = "마우이 열대우림과 폭포, 600개 급커브",
            from = Place("카훌루이", 20.8893, -156.4729, "하와이", "미국"),
            to = Place("하나", 20.7580, -156.0000, "하와이", "미국"),
        ),
        DriveSpot(
            name = "루트 나폴레옹",
            country = "프랑스", countryCode = "FR",
            note = "알프스 협곡을 따라 16개 헤어핀",
            from = Place("그르노블", 45.1885, 5.7245, "오베르뉴론알프", "프랑스"),
            to = Place("가프", 44.5596, 6.0797, "프로방스알프코트다쥐르", "프랑스"),
        ),
        DriveSpot(
            name = "중앙횡단공로",
            country = "대만", countryCode = "TW",
            note = "해발 3,275m를 넘는 산악 종단 도로",
            from = Place("타이중", 24.1477, 120.6736, "타이중", "대만"),
            to = Place("화롄", 23.9769, 121.6015, "화롄", "대만"),
        ),
        DriveSpot(
            name = "아틀란틱 로드",
            country = "노르웨이", countryCode = "NO",
            note = "섬과 섬을 잇는 다리 위 바다 드라이브",
            from = Place("크리스티안순", 63.1105, 7.7280, "뫼레오그롬스달", "노르웨이"),
            to = Place("몰데", 62.7375, 7.1607, "뫼레오그롬스달", "노르웨이"),
        ),
        DriveSpot(
            name = "챕먼스 피크 드라이브",
            country = "남아프리카공화국", countryCode = "ZA",
            note = "케이프타운 대서양 절벽을 깎아 만든 해안도로",
            from = Place("케이프타운", -33.9249, 18.4241, "웨스턴케이프", "남아프리카공화국"),
            to = Place("노르트후크", -34.1040, 18.3720, "웨스턴케이프", "남아프리카공화국"),
        ),
    )

    fun spotOf(name: String): DriveSpot? = spots.firstOrNull { it.name == name }

    /** 국기·국가명 없이 검색 결과에 보여 줄 짧은 설명. */
    fun spotLine(spot: DriveSpot): String = "${spot.from.name} → ${spot.to.name}"
}
