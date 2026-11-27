package com.highwaydash.app.game

/**
 * 화면 투영에 쓰는 횡위치 계산.
 *
 * 렌더러는 카메라 기준 상대 횡위치(도로 중심선 오프셋에서 플레이어 횡위치를 뺀 값)만 알고 있다.
 * 차선 위의 트래픽 차량과 도로 위 아이템은 그 값에 자기 횡오프셋을 더해야 실제 위치에 그려지고,
 * 충돌·획득 판정([RaceSim.checkInteractions], [RaceSim.updateItems])과 같은 좌표를 쓰게 된다.
 * 예전에는 이 덧셈이 빠져 있어 모든 트래픽이 도로 중앙에만 그려지고, 다른 차선의 보이지 않는
 * 차량과 충돌하는 버그가 있었다. 순수 함수라 JVM 단위 테스트로 회귀를 막는다.
 */
object SceneProjection {

    /**
     * 차선 [laneF]의 트래픽 차량을 그릴 때의 화면 횡위치(플레이어 기준).
     * @param centerLatRel 그 지점 도로 중심선의 횡오프셋에서 플레이어 횡위치를 뺀 값(렌더러 rel() 결과)
     */
    fun trafficLat(sim: RaceSim, centerLatRel: Double, laneF: Double): Double =
        centerLatRel + sim.lateralOfLane(laneF)

    /** 도로 위 아이템을 그릴 때의 화면 횡위치(플레이어 기준). */
    fun itemLat(centerLatRel: Double, itemLateral: Double): Double =
        centerLatRel + itemLateral
}
