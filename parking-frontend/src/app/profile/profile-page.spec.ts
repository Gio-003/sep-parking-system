import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { AppConfig } from '../config/app-config';
import { ProfilePage } from './profile-page';

const API = 'http://localhost:8085';
const USER = { id: 1, email: 'ana@example.com', fullName: 'Ana Anić', notifyBeforeMinutes: 5 };

describe('ProfilePage', () => {
  let fixture: ComponentFixture<ProfilePage>;
  let http: HttpTestingController;
  const el = () => fixture.nativeElement as HTMLElement;
  const q = (testId: string) => el().querySelector<HTMLElement>(`[data-testid="${testId}"]`);

  beforeEach(() => {
    localStorage.clear();
    TestBed.configureTestingModule({
      imports: [ProfilePage],
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()],
    });
    TestBed.inject(AppConfig).apply({ parkingApiUrl: API });
    http = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(ProfilePage);
    fixture.detectChanges();
    http.expectOne(`${API}/api/profile`).flush(USER);
    fixture.detectChanges();
  });

  afterEach(() => {
    fixture.destroy();
    http.verify();
    localStorage.clear();
  });

  it('prikazuje trenutno podešavanje', () => {
    expect((q('notify-minutes') as HTMLInputElement).value).toBe('5');
  });

  it('čuva novu vrednost', () => {
    const input = q('notify-minutes') as HTMLInputElement;
    input.value = '15';
    input.dispatchEvent(new Event('input'));
    fixture.detectChanges();
    q('save')!.click();
    const req = http.expectOne(`${API}/api/profile`);
    expect(req.request.method).toBe('PUT');
    expect(req.request.body).toEqual({ notifyBeforeMinutes: 15 });
    req.flush({ ...USER, notifyBeforeMinutes: 15 });
    fixture.detectChanges();
    expect(q('saved')).not.toBeNull();
  });

  it('ne šalje vrednost van 1–60', () => {
    const input = q('notify-minutes') as HTMLInputElement;
    input.value = '0';
    input.dispatchEvent(new Event('input'));
    fixture.detectChanges();
    q('save')!.click();
    http.expectNone(`${API}/api/profile`);
    fixture.detectChanges();
    expect(el().textContent).toContain('Unesite ceo broj od 1 do 60');
  });
});
