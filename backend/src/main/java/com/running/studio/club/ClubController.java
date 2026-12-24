package com.running.studio.club;

import com.running.studio.common.ApiResponse;
import com.running.studio.security.CurrentUser;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 跑团中心接口；访问需 club:access + running:access（见 SecurityConfiguration）。 */
@RestController
@RequestMapping("/api/club")
public class ClubController {
    private final ClubService club;
    private final ClubManagementService clubs;
    private final ClubMemberService members;
    private final ClubActivityService activities;
    private final ClubStatsService stats;
    private final RunnerFriendService friends;
    private final SharedActivityDetailService sharedDetail;

    public ClubController(ClubService club, ClubManagementService clubs, ClubMemberService members, ClubActivityService activities, ClubStatsService stats, RunnerFriendService friends, SharedActivityDetailService sharedDetail) { this.club = club; this.clubs = clubs; this.members = members; this.activities = activities; this.stats = stats; this.friends = friends; this.sharedDetail = sharedDetail; }

    @GetMapping("/me")
    public ApiResponse<ClubService.Me> me(Authentication auth) {
        return ApiResponse.success(club.me(CurrentUser.id(auth)));
    }

    @GetMapping("/runners/search")
    public ApiResponse<List<ClubService.Runner>> search(Authentication auth, @RequestParam String keyword) {
        return ApiResponse.success(club.search(CurrentUser.id(auth), keyword));
    }

    @GetMapping("/eligibility")
    public ApiResponse<ClubManagementService.Eligibility> eligibility(Authentication auth) {
        return ApiResponse.success(clubs.eligibility(CurrentUser.id(auth)));
    }

    @PostMapping("/clubs")
    public ApiResponse<ClubManagementService.ClubCard> create(Authentication auth,
            @Valid @RequestBody ClubManagementService.ClubInput input) {
        return ApiResponse.success(clubs.create(CurrentUser.id(auth), input));
    }

    @PutMapping("/clubs/{id}")
    public ApiResponse<ClubManagementService.ClubCard> update(Authentication auth, @PathVariable long id,
            @Valid @RequestBody ClubManagementService.ClubInput input) {
        return ApiResponse.success(clubs.update(CurrentUser.id(auth), id, input));
    }

    @GetMapping("/clubs")
    public ApiResponse<ClubManagementService.ClubPage> browse(Authentication auth,
            @RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "ALL") String sort,
            @RequestParam(required = false) String region,
            @RequestParam(required = false) String size,
            @RequestParam(required = false) String clubType,
            @RequestParam(required = false) String joinType,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "12") int pageSize) {
        return ApiResponse.success(clubs.browse(CurrentUser.id(auth), keyword, sort, region, size, clubType, joinType, page, pageSize));
    }

    @GetMapping("/plaza-stats")
    public ApiResponse<ClubManagementService.PlazaStats> plazaStats(Authentication auth) {
        return ApiResponse.success(clubs.plazaStats(CurrentUser.id(auth)));
    }

    @GetMapping("/clubs/mine")
    public ApiResponse<ClubManagementService.MyClubs> mine(Authentication auth) {
        return ApiResponse.success(clubs.mine(CurrentUser.id(auth)));
    }

    @GetMapping("/clubs/{id}")
    public ApiResponse<ClubManagementService.ClubCard> detail(Authentication auth, @PathVariable long id) {
        return ApiResponse.success(clubs.detail(CurrentUser.id(auth), id));
    }

    @PostMapping("/clubs/{id}/read")
    public ApiResponse<Boolean> markRead(Authentication auth, @PathVariable long id) {
        clubs.markRead(CurrentUser.id(auth), id);
        return ApiResponse.success(true);
    }

    @PostMapping("/clubs/{id}/apply")
    public ApiResponse<ClubMemberService.JoinResult> apply(Authentication auth, @PathVariable long id,
            @Valid @RequestBody(required = false) ClubMemberService.ApplyInput input) {
        return ApiResponse.success(members.apply(CurrentUser.id(auth), id, input));
    }

    @PostMapping("/clubs/{id}/cancel-application")
    public ApiResponse<ClubMemberService.JoinResult> cancelApplication(Authentication auth, @PathVariable long id) {
        return ApiResponse.success(members.cancelApplication(CurrentUser.id(auth), id));
    }

    @GetMapping("/clubs/{id}/members")
    public ApiResponse<List<ClubMemberService.Member>> members(Authentication auth, @PathVariable long id,
            @RequestParam(required = false) String keyword) {
        return ApiResponse.success(members.members(CurrentUser.id(auth), id, keyword));
    }

    @GetMapping("/clubs/{id}/visibility")
    public ApiResponse<ClubMemberService.Visibility> visibility(Authentication auth, @PathVariable long id) {
        return ApiResponse.success(members.visibility(CurrentUser.id(auth), id));
    }

    @PutMapping("/clubs/{id}/visibility")
    public ApiResponse<ClubMemberService.Visibility> updateVisibility(Authentication auth, @PathVariable long id,
            @RequestBody ClubMemberService.Visibility input) {
        return ApiResponse.success(members.updateVisibility(CurrentUser.id(auth), id, input));
    }

    @GetMapping("/clubs/{id}/applications")
    public ApiResponse<List<ClubMemberService.Application>> applications(Authentication auth, @PathVariable long id) {
        return ApiResponse.success(members.applications(CurrentUser.id(auth), id));
    }

    @PostMapping("/clubs/{id}/applications/{applicationId}/approve")
    public ApiResponse<ClubMemberService.JoinResult> approve(Authentication auth, @PathVariable long id, @PathVariable long applicationId) {
        return ApiResponse.success(members.review(CurrentUser.id(auth), id, applicationId, true));
    }

    @PostMapping("/clubs/{id}/applications/{applicationId}/reject")
    public ApiResponse<ClubMemberService.JoinResult> reject(Authentication auth, @PathVariable long id, @PathVariable long applicationId) {
        return ApiResponse.success(members.review(CurrentUser.id(auth), id, applicationId, false));
    }

    @PostMapping("/clubs/{id}/invite")
    public ApiResponse<ClubMemberService.JoinResult> invite(Authentication auth, @PathVariable long id,
            @Valid @RequestBody ClubMemberService.InviteInput input) {
        return ApiResponse.success(members.invite(CurrentUser.id(auth), id, input));
    }

    @GetMapping("/invitations")
    public ApiResponse<List<ClubMemberService.Invitation>> invitations(Authentication auth) {
        return ApiResponse.success(members.myInvitations(CurrentUser.id(auth)));
    }

    @PostMapping("/invitations/{id}/accept")
    public ApiResponse<ClubMemberService.JoinResult> acceptInvitation(Authentication auth, @PathVariable long id) {
        return ApiResponse.success(members.respondInvitation(CurrentUser.id(auth), id, true));
    }

    @PostMapping("/invitations/{id}/reject")
    public ApiResponse<ClubMemberService.JoinResult> rejectInvitation(Authentication auth, @PathVariable long id) {
        return ApiResponse.success(members.respondInvitation(CurrentUser.id(auth), id, false));
    }

    @PostMapping("/clubs/{id}/leave")
    public ApiResponse<ClubMemberService.JoinResult> leave(Authentication auth, @PathVariable long id) {
        return ApiResponse.success(members.leave(CurrentUser.id(auth), id));
    }

    @PostMapping("/clubs/{id}/members/{userId}/remove")
    public ApiResponse<ClubMemberService.JoinResult> remove(Authentication auth, @PathVariable long id, @PathVariable long userId) {
        return ApiResponse.success(members.remove(CurrentUser.id(auth), id, userId));
    }

    @PutMapping("/clubs/{id}/members/{userId}/role")
    public ApiResponse<ClubMemberService.JoinResult> changeRole(Authentication auth, @PathVariable long id,
            @PathVariable long userId, @Valid @RequestBody ClubMemberService.RoleInput input) {
        return ApiResponse.success(members.changeRole(CurrentUser.id(auth), id, userId, input));
    }

    @PostMapping("/clubs/{id}/dissolve")
    public ApiResponse<ClubMemberService.JoinResult> dissolve(Authentication auth, @PathVariable long id,
            @Valid @RequestBody(required = false) ClubMemberService.DissolveInput input) {
        return ApiResponse.success(members.dissolve(CurrentUser.id(auth), id, input));
    }

    @GetMapping("/clubs/{id}/logs")
    public ApiResponse<List<ClubMemberService.OperationLog>> logs(Authentication auth, @PathVariable long id) {
        return ApiResponse.success(members.logs(CurrentUser.id(auth), id));
    }

    @GetMapping("/notifications")
    public ApiResponse<ClubMemberService.NotificationCenter> notifications(Authentication auth) {
        return ApiResponse.success(members.notifications(CurrentUser.id(auth)));
    }

    @PostMapping("/notifications/read")
    public ApiResponse<ClubMemberService.JoinResult> markNotificationsRead(Authentication auth) {
        return ApiResponse.success(members.markNotificationsRead(CurrentUser.id(auth)));
    }

    @GetMapping("/clubs/{id}/activities")
    public ApiResponse<ClubActivityService.FeedPage> feed(Authentication auth, @PathVariable long id,
            @RequestParam(defaultValue = "1") int page, @RequestParam(defaultValue = "20") int pageSize) {
        return ApiResponse.success(activities.feed(CurrentUser.id(auth), id, page, pageSize));
    }

    @GetMapping("/clubs/{id}/activities/{activityId}")
    public ApiResponse<ClubActivityService.ActivityDetail> activityDetail(Authentication auth, @PathVariable long id,
            @PathVariable long activityId) {
        return ApiResponse.success(activities.detail(CurrentUser.id(auth), id, activityId));
    }

    @PutMapping("/activities/{activityId}/visibility")
    public ApiResponse<ClubActivityService.HideResult> setVisibility(Authentication auth, @PathVariable long activityId,
            @Valid @RequestBody ClubActivityService.HideInput input) {
        return ApiResponse.success(activities.setHidden(CurrentUser.id(auth), activityId, input));
    }

    @GetMapping("/clubs/{id}/leaderboard")
    public ApiResponse<ClubStatsService.Leaderboard> leaderboard(Authentication auth, @PathVariable long id,
            @RequestParam(defaultValue = "WEEK") String period,
            @RequestParam(defaultValue = "DISTANCE") String metric) {
        return ApiResponse.success(stats.leaderboard(CurrentUser.id(auth), id, period, metric));
    }

    @PostMapping("/clubs/{id}/compare")
    public ApiResponse<ClubStatsService.CompareResult> compare(Authentication auth, @PathVariable long id,
            @Valid @RequestBody ClubStatsService.CompareInput input) {
        return ApiResponse.success(stats.compare(CurrentUser.id(auth), id, input));
    }

    @GetMapping("/regions")
    public ApiResponse<List<String>> regions(Authentication auth) {
        return ApiResponse.success(clubs.regions(CurrentUser.id(auth)));
    }

    @GetMapping("/sharing")
    public ApiResponse<ClubService.Sharing> sharing(Authentication auth) {
        return ApiResponse.success(club.sharing(CurrentUser.id(auth)));
    }

    @GetMapping("/friends")
    public ApiResponse<RunnerFriendService.FriendPage> friendList(Authentication auth,
            @RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "10") int pageSize) {
        return ApiResponse.success(friends.list(CurrentUser.id(auth), keyword, page, pageSize));
    }

    @GetMapping("/friends/search")
    public ApiResponse<List<RunnerFriendService.Friend>> friendSearch(Authentication auth, @RequestParam String keyword) {
        return ApiResponse.success(friends.search(CurrentUser.id(auth), keyword));
    }

    @GetMapping("/friends/requests/incoming")
    public ApiResponse<List<RunnerFriendService.Friend>> friendIncoming(Authentication auth) {
        return ApiResponse.success(friends.incoming(CurrentUser.id(auth)));
    }

    @GetMapping("/friends/requests/incoming/count")
    public ApiResponse<Long> friendIncomingCount(Authentication auth) {
        return ApiResponse.success(friends.incomingCount(CurrentUser.id(auth)));
    }

    @PostMapping("/friends/{userId}/request")
    public ApiResponse<RunnerFriendService.FriendResult> friendRequest(Authentication auth, @PathVariable long userId) {
        return ApiResponse.success(friends.request(CurrentUser.id(auth), userId));
    }

    @PostMapping("/friends/requests/{id}/accept")
    public ApiResponse<RunnerFriendService.FriendResult> friendAccept(Authentication auth, @PathVariable long id) {
        return ApiResponse.success(friends.respond(CurrentUser.id(auth), id, true));
    }

    @PostMapping("/friends/requests/{id}/reject")
    public ApiResponse<RunnerFriendService.FriendResult> friendReject(Authentication auth, @PathVariable long id) {
        return ApiResponse.success(friends.respond(CurrentUser.id(auth), id, false));
    }

    @DeleteMapping("/friends/{userId}/request")
    public ApiResponse<RunnerFriendService.FriendResult> friendCancel(Authentication auth, @PathVariable long userId) {
        return ApiResponse.success(friends.cancel(CurrentUser.id(auth), userId));
    }

    @DeleteMapping("/friends/{userId}")
    public ApiResponse<RunnerFriendService.FriendResult> friendRemove(Authentication auth, @PathVariable long userId) {
        return ApiResponse.success(friends.remove(CurrentUser.id(auth), userId));
    }

    @GetMapping("/friends/{userId}/homepage")
    public ApiResponse<RunnerFriendService.Homepage> friendHomepage(Authentication auth, @PathVariable long userId,
            @RequestParam(defaultValue = "1") int page, @RequestParam(defaultValue = "10") int pageSize) {
        return ApiResponse.success(friends.homepage(CurrentUser.id(auth), userId, page, pageSize));
    }

    /** 跑友共享运动详情：与本人运动详情同形状，后端按共享设置脱敏，前端复用同一详情页。 */
    @GetMapping("/friends/{userId}/activities/{activityId}/full")
    public ApiResponse<SharedActivityDetailService.FullDetail> sharedFullDetail(Authentication auth,
            @PathVariable long userId, @PathVariable long activityId) {
        return ApiResponse.success(sharedDetail.fullDetail(CurrentUser.id(auth), userId, activityId));
    }

    @PutMapping("/sharing")
    public ApiResponse<ClubService.Sharing> updateSharing(Authentication auth, @Valid @RequestBody ClubService.Sharing input) {
        return ApiResponse.success(club.updateSharing(CurrentUser.id(auth), input));
    }
}
