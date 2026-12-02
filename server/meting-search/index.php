<?php
declare(strict_types=1);

use Metowolf\Meting;

require_once __DIR__ . '/src/meting.php';

header('X-Content-Type-Options: nosniff');
header('Referrer-Policy: no-referrer');

function respond_error(int $status, string $message): never
{
    http_response_code($status);
    header('Content-Type: application/json; charset=utf-8');
    echo json_encode(['error' => $message], JSON_UNESCAPED_UNICODE | JSON_INVALID_UTF8_SUBSTITUTE);
    exit;
}

function respond_json(array $data, int $cacheSeconds = 30): never
{
    http_response_code(200);
    header('Content-Type: application/json; charset=utf-8');
    header('Cache-Control: public, max-age=' . $cacheSeconds);
    echo json_encode($data, JSON_UNESCAPED_UNICODE | JSON_INVALID_UTF8_SUBSTITUTE);
    exit;
}

function query_endpoint(string $baseUrl, string $type, string $id): string
{
    return $baseUrl . '?' . http_build_query(
        ['server' => 'netease', 'type' => $type, 'id' => $id],
        '',
        '&',
        PHP_QUERY_RFC3986
    );
}

function is_numeric_id(string $value): bool
{
    return preg_match('/\A[0-9]{1,24}\z/D', $value) === 1 && (int)$value > 0;
}

function allowed_netease_url(string $url, bool $image = false): bool
{
    $parts = parse_url($url);
    if ($parts === false || strtolower($parts['scheme'] ?? '') !== 'https') {
        return false;
    }

    $host = strtolower($parts['host'] ?? '');
    if ($image) {
        return in_array($host, ['p3.music.126.net', 'p4.music.126.net'], true);
    }

    return preg_match('/\A[a-z0-9.-]+\.music\.126\.net\z/D', $host) === 1;
}

function respond_redirect(string $url, bool $image = false): never
{
    if (!allowed_netease_url($url, $image)) {
        respond_error(502, 'Upstream URL unavailable');
    }

    http_response_code(302);
    header('Cache-Control: private, max-age=30');
    header('Location: ' . $url);
    exit;
}

if (($_SERVER['REQUEST_METHOD'] ?? '') !== 'GET') {
    header('Allow: GET');
    respond_error(405, 'Method not allowed');
}

$type = $_GET['type'] ?? null;
$id = $_GET['id'] ?? null;
$server = $_GET['server'] ?? 'netease';
if (!is_string($type) || !is_string($id) || !is_string($server) || $server !== 'netease') {
    respond_error(400, 'Invalid request');
}
if (!in_array($type, ['search', 'url', 'pic', 'lrc'], true)) {
    respond_error(400, 'Unsupported type');
}

$baseUrl = rtrim((string)getenv('METING_PUBLIC_BASE_URL'), '/') . '/';
$baseParts = parse_url($baseUrl);
if (
    $baseParts === false ||
    strtolower($baseParts['scheme'] ?? '') !== 'https' ||
    empty($baseParts['host']) ||
    isset($baseParts['user']) ||
    isset($baseParts['pass']) ||
    isset($baseParts['query']) ||
    isset($baseParts['fragment']) ||
    preg_match('/[\r\n]/', $baseUrl) === 1
) {
    respond_error(500, 'Service URL is not configured');
}

$page = 1;
$limit = 30;
if ($type === 'search') {
    $keyword = trim($id);
    if (
        preg_match('//u', $keyword) !== 1 ||
        preg_match('/\A.{1,100}\z/us', $keyword) !== 1 ||
        preg_match('/[\x00-\x1F\x7F]/u', $keyword) === 1
    ) {
        respond_error(400, 'Invalid search keyword');
    }

    $rawPage = $_GET['page'] ?? '1';
    $rawLimit = $_GET['limit'] ?? '30';
    if (
        !is_string($rawPage) || !ctype_digit($rawPage) || (int)$rawPage < 1 || (int)$rawPage > 100 ||
        !is_string($rawLimit) || !ctype_digit($rawLimit) || (int)$rawLimit < 1 || (int)$rawLimit > 30
    ) {
        respond_error(400, 'Invalid pagination');
    }
    $page = (int)$rawPage;
    $limit = (int)$rawLimit;
} elseif (!is_numeric_id($id)) {
    respond_error(400, 'Invalid song ID');
}

$api = new Meting('netease');
$api->format(true);

try {
    if ($type === 'search') {
        $raw = $api->search($keyword, ['page' => $page, 'limit' => $limit]);
        $songs = json_decode((string)$raw, true, 512, JSON_THROW_ON_ERROR);
        if (!is_array($songs)) {
            respond_error(502, 'Search provider returned an invalid response');
        }

        $results = [];
        foreach ($songs as $song) {
            if (!is_array($song)) {
                continue;
            }
            $songId = (string)($song['url_id'] ?? '');
            if (!is_numeric_id($songId)) {
                continue;
            }

            $pictureId = (string)($song['pic_id'] ?? '');
            $lyricId = (string)($song['lyric_id'] ?? '');
            $artists = $song['artist'] ?? [];
            $results[] = [
                'name' => (string)($song['name'] ?? ''),
                'artist' => is_array($artists) ? implode('/', array_map('strval', $artists)) : '',
                'url' => query_endpoint($baseUrl, 'url', $songId),
                'pic' => is_numeric_id($pictureId) ? query_endpoint($baseUrl, 'pic', $pictureId) : '',
                'lrc' => is_numeric_id($lyricId) ? query_endpoint($baseUrl, 'lrc', $lyricId) : '',
            ];
        }
        respond_json($results);
    }

    if ($type === 'url') {
        $resolved = json_decode((string)$api->url($id, 320), true, 512, JSON_THROW_ON_ERROR);
        $url = is_array($resolved) ? (string)($resolved['url'] ?? '') : '';
        if (str_starts_with(strtolower($url), 'http://')) {
            $url = 'https://' . substr($url, 7);
        }
        respond_redirect($url);
    }

    if ($type === 'pic') {
        $resolved = json_decode((string)$api->pic($id, 300), true, 512, JSON_THROW_ON_ERROR);
        $url = is_array($resolved) ? (string)($resolved['url'] ?? '') : '';
        respond_redirect($url, true);
    }

    $lyric = json_decode((string)$api->lyric($id), true, 512, JSON_THROW_ON_ERROR);
    $text = is_array($lyric) ? (string)($lyric['lyric'] ?? '') : '';
    if (strlen($text) > 100000) {
        respond_error(502, 'Lyrics response too large');
    }
    http_response_code(200);
    header('Content-Type: text/plain; charset=utf-8');
    header('Cache-Control: public, max-age=300');
    echo $text;
    exit;
} catch (Throwable $error) {
    error_log('Meting upstream request failed: ' . get_class($error));
    respond_error(502, 'Upstream request failed');
}
