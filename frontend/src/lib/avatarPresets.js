const names = [
  "Áo vàng", "Kính và tai nghe", "Tạp dề xanh", "Mũ lưỡi trai đỏ", "Nơ tím", "Mũ cam",
      "Bác sĩ áo xanh", "Đàn ghi-ta", "Khăn buộc tóc", "Máy ảnh", "Nhà thám hiểm", "Thợ cắt tóc",
  "Balo và kính", "Áo xanh và tai nghe", "Bác sĩ áo trắng", "Đầu bếp", "Họa sĩ", "Kỹ sư",
      "Áo vest", "Người giao hàng", "Mũ rơm", "Ông đeo kính", "Bà tóc bạc", "Phi công",
];

export const presets = names.map((name, index) => ({
  name,
  src: `/avatars/${String(index + 1).padStart(2, "0")}.jpg`,
}));
