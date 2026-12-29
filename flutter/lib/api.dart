import 'dart:convert';
import 'package:http/http.dart' as http;
import 'package:shared_preferences/shared_preferences.dart';

const url = 'https://czcjtylbazknesypsjhy.supabase.co';
const key = 'sb_publishable_Lz8252gxKlBhlNUN8Hix_w_ETgqhSk9';
String? _access;

Future<void> _auth(String grant, Map<String, String> body) async {
  final r = await http.post(Uri.parse('$url/auth/v1/token?grant_type=$grant'),
      headers: {'apikey': key, 'Content-Type': 'application/json'}, body: jsonEncode(body));
  final j = jsonDecode(r.body);
  if (r.statusCode >= 300) throw Exception(j['error_description'] ?? j['msg'] ?? 'Sign in failed');
  _access = j['access_token'];
  (await SharedPreferences.getInstance()).setString('refresh', j['refresh_token']);
}

Future<void> signIn(String email, String password) => _auth('password', {'email': email, 'password': password});

Future<bool> restore() async {
  final t = (await SharedPreferences.getInstance()).getString('refresh');
  if (t == null) return false;
  try {
    await _auth('refresh_token', {'refresh_token': t});
    return true;
  } catch (_) {
    return false;
  }
}

Future<void> signOut() async {
  _access = null;
  (await SharedPreferences.getInstance()).remove('refresh');
}

Future<dynamic> rest(String method, String path, [Map<String, dynamic>? body, bool retry = true]) async {
  final req = http.Request(method, Uri.parse('$url/rest/v1/$path'))
    ..headers.addAll({'apikey': key, 'Authorization': 'Bearer $_access', 'Content-Type': 'application/json'});
  if (body != null) req.body = jsonEncode(body);
  final r = await http.Response.fromStream(await req.send());
  if (r.statusCode == 401 && retry && await restore()) return rest(method, path, body, false);
  if (r.statusCode >= 300) throw Exception('Request failed (${r.statusCode})');
  return r.body.isEmpty ? null : jsonDecode(r.body);
}
