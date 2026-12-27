package com.kr.moon.talktogether.group.repository;

import com.kr.moon.talktogether.group.entity.Group;
import com.kr.moon.talktogether.group.entity.GroupMember;
import com.kr.moon.talktogether.group.entity.GroupRole;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;

public interface GroupMemberRepository extends JpaRepository<GroupMember, Long> {

    interface MyGroupRow {
        Group getJoinedGroup();
        GroupRole getMyRole();
        LocalDateTime getMyJoinedAt();
        long getMemberCount();
    }

    /** 사용자가 속한 그룹을 최근에 들어간 순서로 가져온다. 삭제된 그룹은 뺀다. */
    @Query("""
            select g as joinedGroup, m.role as myRole, m.joinedAt as myJoinedAt,
                   (select count(o) from GroupMember o where o.group = g) as memberCount
            from GroupMember m join m.group g
            where m.user.userId = :userId
              and g.groupStatus <> com.kr.moon.talktogether.group.entity.GroupStatus.DELETED
            order by m.joinedAt desc, m.id desc
            """)
    List<MyGroupRow> findMyGroups(@Param("userId") Long userId);
}
