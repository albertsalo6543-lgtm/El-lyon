using System.Text.Encodings.Web;
using Bible.Api.Data;
using Bible.Api.Domain;
using Microsoft.AspNetCore.Authorization;
using Microsoft.AspNetCore.Mvc;
using Microsoft.EntityFrameworkCore;

namespace Bible.Api.Controllers;

[AllowAnonymous]
public sealed class PrivacyController(AppDbContext db) : ControllerBase
{
    [HttpGet("/privacy")]
    [HttpGet("/privacidad")]
    public async Task<IActionResult> Policy(CancellationToken ct)
    {
        var email = await db.AppSettings.AsNoTracking().Where(s => s.Key == SettingKeys.PrivacyContact).Select(s => s.Value).FirstOrDefaultAsync(ct);
        var contact = string.IsNullOrWhiteSpace(email)
            ? "Contacto pendiente de configurar / Contact pending / 문의 이메일 설정 대기 중"
            : HtmlEncoder.Default.Encode(email);
        Response.Headers.CacheControl = "no-cache";
        return Content(Page.Replace("CONTACT_TOKEN", contact), "text/html; charset=utf-8");
    }
    private const string Page = """
<!doctype html><html lang="es"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>Privacidad · Biblia El Elyon</title><style>body{margin:0;background:#faf7ef;color:#30281c;font:17px/1.7 system-ui,sans-serif}main{max-width:820px;margin:auto;padding:48px 24px}h1{line-height:1.2}h2{margin-top:48px;border-bottom:1px solid #c4a86d}a{color:#705018}.meta{color:#695e4b}</style></head><body><main><p class="meta">ELYON · BIBLIA EL ELYON</p><h1>Política de privacidad / Privacy policy / 개인정보 처리방침</h1><p class="meta">19 noviembre 2026 · 19 November 2026 · 2026년 11월 19일</p><h2>Español</h2>
<p>Elyon ofrece Biblia El Elyon para leer y estudiar ediciones bíblicas. La app no requiere una cuenta de lector.</p>
<p><strong>Conexión.</strong> Al consultar el catálogo o descargar una edición, la app se conecta por HTTPS al servicio de Elyon. La infraestructura que entrega la API procesa la dirección IP y datos técnicos de la solicitud. El servidor conserva registros rotativos de acceso para operar el servicio y diagnosticar errores. En la configuración revisada, nginx rota los registros diariamente y conserva 14 rotaciones. El servidor también cuenta las descargas de cada edición.</p>
<p><strong>Datos de estudio.</strong> Los marcadores, resaltados, notas, historial de lectura, ajustes y ediciones descargadas se guardan en el dispositivo. Cuando activás la copia de seguridad de Android, Android puede respaldar los ajustes y datos de estudio en tu cuenta. También podés exportar o importar una copia desde Ajustes. El destino y la conservación de una copia exportada dependen de dónde la guardes.</p>
<p><strong>Control de tus datos.</strong> Podés eliminar los datos locales desde los ajustes de Android. Para administrar las copias del sistema, usá los controles de copia de seguridad de Android y de tu cuenta. Las copias exportadas se eliminan donde las hayas guardado. Los registros del servidor se eliminan según la rotación indicada.</p>
<p><strong>Contacto.</strong> Elyon, <strong>CONTACT_TOKEN</strong>.</p>
<h2>English</h2>
<p>Elyon provides El Elyon Bible for reading and studying Bible editions. A reader account is not required.</p>
<p><strong>Connection.</strong> When you open the catalog or download an edition, the app connects to Elyon’s service over HTTPS. The infrastructure that delivers the API processes your IP address and technical request data. The server keeps rotating access logs to operate the service and diagnose issues. In the configuration reviewed, nginx rotates logs daily and retains 14 rotations. The server also counts downloads per edition.</p>
<p><strong>Study data.</strong> Bookmarks, highlights, notes, reading history, settings and downloaded editions are stored on your device. If you enable Android backup, Android may back up settings and study data to your account. Settings also lets you export or import a backup. Where an exported copy is stored and how long it is retained depends on the destination you choose.</p>
<p><strong>Your data controls.</strong> You can delete local app data in Android settings. Use Android and account backup controls to manage system backups, and delete exported copies where you saved them. Server logs expire according to the rotation described above.</p>
<p><strong>Contact.</strong> Elyon, <strong>CONTACT_TOKEN</strong>.</p>
<h2>한국어</h2>
<p>Elyon은 성경을 읽고 공부할 수 있는 엘엘룐성경 앱을 제공합니다. 읽기 기능을 이용하기 위해 계정을 만들 필요는 없습니다.</p>
<p><strong>인터넷 연결.</strong> 번역본 목록을 확인하거나 파일을 내려받을 때 앱은 HTTPS로 Elyon 서비스에 연결합니다. API를 제공하는 인프라에서 IP 주소와 요청에 관한 기술 정보를 처리합니다. 서비스 운영과 오류 진단을 위해 서버 접근 로그를 보관합니다. 확인된 구성에서는 nginx가 로그를 매일 교체하고 14회분을 보관합니다. 서버는 번역본별 다운로드 횟수도 집계합니다.</p>
<p><strong>학습 데이터.</strong> 책갈피, 형광펜, 메모, 읽기 기록, 설정과 내려받은 번역본은 기기에 저장됩니다. Android 백업을 활성화하면 설정과 학습 데이터가 계정에 백업될 수 있습니다. 앱 설정에서도 백업 파일을 내보내고 가져올 수 있습니다. 내보낸 파일의 보관 위치와 기간은 사용자가 선택한 저장 위치에 따라 달라집니다.</p>
<p><strong>데이터 관리.</strong> Android 설정에서 앱의 기기 내 데이터를 삭제할 수 있습니다. 시스템 백업은 Android와 계정의 백업 설정에서 관리하고, 내보낸 파일은 저장한 위치에서 삭제할 수 있습니다. 서버 로그는 위에 안내된 보관 방식에 따라 삭제됩니다.</p>
<p><strong>문의.</strong> Elyon, <strong>CONTACT_TOKEN</strong>.</p></main></body></html>
""";
}
