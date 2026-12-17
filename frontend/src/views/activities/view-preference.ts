const key='paochong-activities-density-v1';
export function readCompactView():boolean{try{return localStorage.getItem(key)!=='comfortable';}catch{return true;}}
export function saveCompactView(compact:boolean):void{try{localStorage.setItem(key,compact?'compact':'comfortable');}catch{/* The current page still remembers the user's choice. */}}
