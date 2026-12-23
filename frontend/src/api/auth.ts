import {get,send} from './client';
import type {AuthStatus} from '../types/device';
export const authApi={status:()=>get<AuthStatus>('/auth/status'),setup:(password:string)=>send<AuthStatus>('POST','/auth/setup',{password}),login:(username:string,password:string,rememberMe=true)=>send<AuthStatus>('POST','/auth/login',{username,password,rememberMe}),register:(username:string,nickname:string,password:string,confirmPassword:string)=>send<AuthStatus>('POST','/auth/register',{username,nickname,password,confirmPassword}),logout:()=>send<void>('POST','/auth/logout')};
