package ai.spring.demo.ai.playground.persistence;

import org.apache.ibatis.annotations.*;

@Mapper
public interface AccountMapper {
    record Account(String userId, String username, String passwordHash, String displayName, String role, boolean enabled) {}
    String COLUMNS="user_id,username,password_hash,display_name,role,enabled";
    @Select("SELECT " + COLUMNS + " FROM as_users WHERE username=#{username}")
    Account findByUsername(String username);
    @Select("SELECT " + COLUMNS + " FROM as_users WHERE user_id=#{userId}")
    Account findById(String userId);
    @Insert("INSERT INTO as_users(user_id,username,password_hash,display_name,role,enabled) VALUES(#{userId},#{username},#{passwordHash},#{displayName},#{role},#{enabled})")
    void insert(Account account);
}
