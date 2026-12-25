package com.runningcity.user.repository;

/**
 * 쇼룸 목록에 필요한 사용자 컬럼만 읽는 프로젝션.
 * User 엔티티를 읽으면 사용자마다 user_preferences 조회가 한 번씩 따라 나간다.
 */
public interface UserBriefView {
    Long getUserId();
    String getNickname();
    Integer getLevel();
}
