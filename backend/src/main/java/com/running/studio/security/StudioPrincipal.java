package com.running.studio.security;

import java.util.List;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.User;

public class StudioPrincipal extends User {
    private final Long id;
    private final String nickname;
    private final String role;
    private final int authVersion;
    public StudioPrincipal(Long id, String username, String nickname, String hash) {
        this(id,username,nickname,hash,"USER",true,0,List.of("running:access","device:manage","fit:import","club:access","ranking:access","race:access"));
    }
    public StudioPrincipal(Long id,String username,String nickname,String hash,String role,boolean enabled,int version,List<String> permissions){
        super(username,hash,enabled,true,true,true,java.util.stream.Stream.concat(java.util.stream.Stream.of("ROLE_"+role),permissions.stream()).map(SimpleGrantedAuthority::new).toList());this.id=id;this.nickname=nickname;this.role=role;this.authVersion=version;
    }
    public Long getId() { return id; }
    public String getNickname() { return nickname; }
    public String getRole(){return role;}public int getAuthVersion(){return authVersion;}
}
