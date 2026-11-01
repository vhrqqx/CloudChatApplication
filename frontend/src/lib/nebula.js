const tags={TASK_V1:'Công việc',TASK_FORWARD_V1:'Công việc chuyển tiếp',POLL_V1:'Bình chọn',POLL_FORWARD_V1:'Bình chọn chuyển tiếp',CHECKIN_V1:'Điểm danh',CHECKIN_FORWARD_V1:'Điểm danh chuyển tiếp',SUBGROUP_REQ_V1:'Đề xuất nhóm con',SUBGROUP_REQ_FORWARD_V1:'Đề xuất nhóm con chuyển tiếp',SUBGROUP_MERGE_REQ:'Yêu cầu sáp nhập nhóm',SUBGROUP_MERGE_FORWARD_V1:'Yêu cầu sáp nhập chuyển tiếp',META_UPDATE:'Cập nhật thông tin'};
export function nebulaMessage(content){
 let value=String(content??''),legacySource='';
 for(let i=0;i<8;i++){const wrapper=/^↪ Chuyển tiếp từ ([^\n]+):\n([\s\S]*)$/.exec(value);if(!wrapper)break;legacySource=wrapper[1];value=wrapper[2];}
 const match=/^\[([A-Z0-9_]+)\]([a-zA-Z0-9-]+)(?:\|([^\n]*))?$/.exec(value);
 if(!match||!tags[match[1]])return null;
 let source=legacySource;try{source=decodeURIComponent(match[3]??legacySource);}catch{}
 return{tag:match[1],id:match[2],source,label:tags[match[1]],hidden:match[1]==='META_UPDATE'};
}
export function nebulaPreview(content){const parsed=nebulaMessage(content);if(parsed)return `[${parsed.label}]`;if(/^\[(TASK|POLL|CHECKIN|SUBGROUP|META_UPDATE)/.test(content??''))return '[Nội dung cộng tác]';return null;}
