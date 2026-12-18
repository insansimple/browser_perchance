// Program Rust yang mencetak halaman web.
// Klik "Run di Browser" — kode Rust langsung dijalankan di browser, tanpa tiruan jendela Windows.
// Saat diexport ke Windows, halaman ini dibuka dengan WebView2.

fn main() {
    // r##"..."## = string mentah: HTML bebas pakai tanda kutip & kurung kurawal.
    // HTML dikirim sebagai ARGUMEN "{}" — bukan format string — supaya
    // kurung kurawal CSS di dalamnya tidak disalahartikan println!.
    println!("{}", r##"<!DOCTYPE html>
<html lang="id">
<head>
<meta charset="utf-8">
<title>Aplikasi Rust Maker</title>
<style>
  body { font-family: Arial, sans-serif; margin: 0; background: #101623; color: #eef2f8; }
  .kartu { max-width: 420px; margin: 56px auto; background: #1b2740; border: 1px solid #2d3d5f; border-radius: 16px; padding: 28px; text-align: center; }
  h1 { margin: 0 0 8px; font-size: 24px; }
  p { color: #a8bad4; line-height: 1.55; }
  .angka { font-size: 56px; font-weight: 800; color: #ffb25e; margin: 14px 0; }
  button { background: #f74c00; color: #fff; border: 0; border-radius: 9px; padding: 10px 18px; font-size: 15px; cursor: pointer; margin: 2px; }
  button.kurang { background: #2d3d5f; }
</style>
</head>
<body>
  <div class="kartu">
    <h1>Halo dari Rust!</h1>
    <p>Halaman ini dibuat oleh program Rust di editor,<br>lalu ditampilkan di browser.</p>
    <div class="angka" id="angka">0</div>
    <button class="kurang" onclick="ubah(-1)">- Kurang</button>
    <button onclick="ubah(1)">+ Tambah</button>
    <p><small>Coba ubah teks &lt;h1&gt; di kode Rust, lalu Run lagi.</small></p>
  </div>
  <script>
    var n = 0;
    function ubah(d) { n += d; document.getElementById('angka').textContent = n; }
  </script>
</body>
</html>"##);
}
