import { Component, OnDestroy, OnInit } from '@angular/core';
import { FormBuilder, FormGroup, Validators } from '@angular/forms';
import { ActivatedRoute, Router } from '@angular/router';
import { AuthService } from '../../service/auth.service';
import { UserService } from '../../service/user.service';
import { Subject } from 'rxjs';
import { takeUntil } from 'rxjs/operators';
import { CommonModule } from '@angular/common';
import { ReactiveFormsModule } from '@angular/forms';

interface DisplayMessage {
  msgType: string;
  msgBody: string;
}

@Component({
  selector: 'app-login',
  imports: [CommonModule, ReactiveFormsModule],
  templateUrl: './login.html',
  styleUrls: ['./login.css']
})
export class Login implements OnInit, OnDestroy {

  title = 'Login';

  form!: FormGroup;

  submitted = false;

  notification?: DisplayMessage;

  returnUrl!: string;

  private ngUnsubscribe: Subject<void> = new Subject<void>();

  constructor(
    private userService: UserService,
    private authService: AuthService,
    private router: Router,
    private route: ActivatedRoute,
    private formBuilder: FormBuilder
  ) { }

  ngOnInit() {

    // Preuzimanje eventualne poruke prosleđene preko rute
    this.route.params
      .pipe(takeUntil(this.ngUnsubscribe))
      .subscribe((params: any) => {
        this.notification = params as DisplayMessage;
      });

    // URL na koji se korisnik vraća nakon prijave
    this.returnUrl =
      this.route.snapshot.queryParams['returnUrl'] || '/home';

    // Inicijalizacija login forme
    this.form = this.formBuilder.group({
      username: ['', Validators.required],
      password: [
        '',
        [
          Validators.required,
          Validators.minLength(3),
          Validators.maxLength(32)
        ]
      ]
    });
  }

  ngOnDestroy() {
    this.ngUnsubscribe.next();
    this.ngUnsubscribe.complete();
  }

  onSubmit() {

    // Provera validnosti forme
    if (this.form.invalid) {
      this.form.markAllAsTouched();
      return;
    }

    this.submitted = true;
    this.notification = undefined;

    // Slanje zahteva za prijavu
    this.authService.login(this.form.value)
      .subscribe({

        next: data => {

          console.log('Login successful', data);

          // Preuzimanje informacija o trenutno prijavljenom korisniku
          this.userService.getMyInfo().subscribe({
            next: (user) => {

              if (user.mustChangePassword) {
                this.router.navigate(['/change-password']);
              } else {
                this.router.navigateByUrl(this.returnUrl);
              }

            },
            error: err => {
              console.error('Error fetching user information:', err);
              this.submitted = false;

              this.notification = {
                msgType: 'error',
                msgBody: 'Failed to retrieve user information.'
              };
            }
          });

        },

        error: err => {

          console.error('Login error:', err);

          this.submitted = false;

          if (err.status === 403) {

            this.notification = {
              msgType: 'error',
              msgBody: 'Account activation required.'
            };

          } else if (err.status === 401) {

            this.notification = {
              msgType: 'error',
              msgBody: 'Incorrect username or password.'
            };

          } else if (err.status === 429) {

            this.notification = {
              msgType: 'error',
              msgBody: 'Too many login attempts. Try again later.'
            };

          } else {

            this.notification = {
              msgType: 'error',
              msgBody: 'An error occurred. Try again.'
            };

          }
        }
      });
  }
}