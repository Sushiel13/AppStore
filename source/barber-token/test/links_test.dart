import 'package:flutter_test/flutter_test.dart';
import 'package:barbertoken/links.dart';

void main() {
  test('Barber Queue pages stay in the app', () {
    expect(staysInApp(Uri.parse(startUrl)), isTrue);
    expect(staysInApp(Uri.parse('https://appbucket.in/barber/index.html?s=AB12CD&tv=1')), isTrue);
    expect(staysInApp(Uri.parse('https://appbucket.in/apps/barber-queue/privacy.html')), isTrue);
  });
  test('Other links open outside', () {
    expect(staysInApp(Uri.parse('https://wa.me/?text=hi')), isFalse);
    expect(staysInApp(Uri.parse('https://appbucket.in/#/app/adshield')), isFalse);
    expect(staysInApp(Uri.parse('tel:+919999999999')), isFalse);
    expect(staysInApp(Uri.parse('mailto:a@b.com')), isFalse);
  });
}
