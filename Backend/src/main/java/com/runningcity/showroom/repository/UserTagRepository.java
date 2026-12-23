package com.runningcity.showroom.repository;


import com.runningcity.showroom.entity.UserTag;
import com.runningcity.user.entity.User;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.util.List;


public interface UserTagRepository extends JpaRepository<UserTag, Long> {
    List<UserTag> findAllByUserId(Long userId);

    @Modifying
    @Query(value = "DELETE FROM user_tags WHERE user_id = :userId", nativeQuery = true)
    int deleteAllByUserId(Long userId);

    // 단건 조회(findAllByUserId)는 정렬이 없다. 묶음 조회는 결과가 흔들리지 않게 id 순으로 고정한다.
    List<UserTag> findAllByUserIdInOrderByIdAsc(java.util.Collection<Long> userIds);
}
