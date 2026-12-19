import {get} from './client';

export interface GlobalRankRow{
 rank:number;nickname:string;avatar:string|null;runnerCode:string|null;self:boolean;
 runCount:number;totalDistanceM:number;averagePaceSeconds:number|null;
 longestDistanceM:number|null;bestSeconds:number|null;rankChange:number|null;
}
export interface GlobalMyRank{
 nickname:string;avatar:string|null;rank:number|null;runCount:number;
 totalDistanceM:number;bestSeconds:number|null;gapDistanceM:number|null;gapSeconds:number|null;
}
export interface GlobalBoard{
 board:string;from:string|null;to:string|null;updatedAt:string;
 participantCount:number;rows:GlobalRankRow[];mine:GlobalMyRank;
}
export const rankingApi={
 board:(board:string)=>get<GlobalBoard>('/ranking?board='+encodeURIComponent(board)),
};
