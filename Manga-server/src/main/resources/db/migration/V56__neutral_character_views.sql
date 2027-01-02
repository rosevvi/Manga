-- 正侧背视图也用于非人形角色。仅更新未被管理员改写的默认构图。
UPDATE manga_image_view_template
SET prompt = '正面平视，主体居中，从顶部到底部完整入画。清楚呈现正面轮廓、两侧结构与标志性细节。背景简洁，轮廓四周适当留白。'
WHERE visual_kind = 'FRONT' AND name = '正面全身'
  AND prompt = '正面平视，完整展示主体从顶部到落地位置的轮廓。保持自然放松的姿态，双侧结构、衣物层次与标志性配饰清晰可见。背景简洁，轮廓四周适当留白。';

UPDATE manga_image_view_template
SET prompt = '平视正侧面，主体正面朝画面右侧，完整呈现侧面轮廓、厚度与前后层次。轮廓周围保留干净空间。'
WHERE visual_kind = 'SIDE' AND name = '侧面全身'
  AND prompt = '平视正侧面，主体朝画面右侧，自然站立，完整呈现侧面轮廓、前后层次与垂坠结构。轮廓周围保留干净空间。';

UPDATE manga_image_view_template
SET prompt = '从正后方平视，主体背面朝向观察者，完整展示背面轮廓、结构层次与标志性细节。各部位的相对位置与正面设定一致。'
WHERE visual_kind = 'BACK' AND name = '背面全身'
  AND prompt = '从正后方平视，主体背对观察者。完整展示背面的发型、服饰结构、背负物及下摆轮廓，保持两侧配件的位置与原设定一致。';
