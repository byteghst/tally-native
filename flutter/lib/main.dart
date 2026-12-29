import 'package:flutter/material.dart';
import 'package:google_fonts/google_fonts.dart';
import 'api.dart' as api;

void main() => runApp(const App());

class App extends StatelessWidget {
  const App({super.key});
  ThemeData _theme(Brightness b) {
    final t = ThemeData(colorSchemeSeed: const Color(0xFFFF5016), brightness: b);
    return t.copyWith(textTheme: GoogleFonts.tiroBanglaTextTheme(t.textTheme));
  }

  @override
  Widget build(BuildContext context) => MaterialApp(
      title: 'Tally', theme: _theme(Brightness.light), darkTheme: _theme(Brightness.dark), home: const Gate());
}

class Gate extends StatefulWidget {
  const Gate({super.key});
  @override
  State<Gate> createState() => _GateState();
}

class _GateState extends State<Gate> {
  bool? signedIn;
  final email = TextEditingController(), password = TextEditingController();

  @override
  void initState() {
    super.initState();
    api.restore().then((v) => setState(() => signedIn = v));
  }

  Future<void> login() async {
    try {
      await api.signIn(email.text.trim(), password.text);
      if (mounted) setState(() => signedIn = true);
    } catch (e) {
      if (mounted) ScaffoldMessenger.of(context).showSnackBar(SnackBar(content: Text('$e')));
    }
  }

  @override
  Widget build(BuildContext context) {
    if (signedIn == null) return const Scaffold(body: Center(child: CircularProgressIndicator()));
    if (signedIn!) return Exams(onSignOut: () async {
      await api.signOut();
      setState(() => signedIn = false);
    });
    return Scaffold(
        body: Center(
            child: ListView(shrinkWrap: true, padding: const EdgeInsets.all(24), children: [
      const Text('Tally', style: TextStyle(fontSize: 36)),
      TextField(controller: email, keyboardType: TextInputType.emailAddress, decoration: const InputDecoration(labelText: 'Email')),
      TextField(controller: password, obscureText: true, decoration: const InputDecoration(labelText: 'Password')),
      const SizedBox(height: 16),
      FilledButton(onPressed: login, child: const Text('Sign in')),
    ])));
  }
}

String score(Map e) {
  double n(String k) => (e[k] as num?)?.toDouble() ?? 0;
  final total = n('mcq_count') * n('mcq_marks_each') + n('written_count') * n('written_marks_each');
  if (e['mcq_correct'] == null && e['written_marks_obtained'] == null && e['manual_score_override'] == null) {
    return '—';
  }
  final got = e['manual_score_override'] != null
      ? n('manual_score_override')
      : n('mcq_correct') * n('mcq_marks_each') - n('mcq_wrong') * n('negative_mark_per_wrong') + n('written_marks_obtained');
  return '${got.toStringAsFixed(2)} / ${total.toStringAsFixed(0)}';
}

class Exams extends StatefulWidget {
  const Exams({super.key, required this.onSignOut});
  final VoidCallback onSignOut;
  @override
  State<Exams> createState() => _ExamsState();
}

class _ExamsState extends State<Exams> {
  late Future<dynamic> data = load();
  Future<dynamic> load() => api.rest('GET', 'exams?select=*&order=date.desc');
  Future<void> reload() async {
    setState(() {
      data = load();
    });
    await data;
  }

  @override
  Widget build(BuildContext context) => Scaffold(
        appBar: AppBar(title: const Text('Exams'), actions: [
          IconButton(onPressed: widget.onSignOut, icon: const Icon(Icons.logout))
        ]),
        body: RefreshIndicator(
            onRefresh: reload,
            child: FutureBuilder(
                future: data,
                builder: (context, s) {
                  if (s.hasError) return ListView(children: [ListTile(title: Text('${s.error}'))]);
                  if (!s.hasData) return const Center(child: CircularProgressIndicator());
                  final list = s.data as List;
                  return ListView(children: [
                    for (final e in list)
                      ListTile(title: Text('${e['name']}'), subtitle: Text('${e['date']}'), trailing: Text(score(e)))
                  ]);
                })),
      );
}
