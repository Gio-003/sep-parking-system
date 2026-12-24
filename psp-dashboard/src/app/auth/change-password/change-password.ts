
import { Component } from '@angular/core';
import {
  AbstractControl,
  FormBuilder,
  FormGroup,
  ReactiveFormsModule,
  ValidationErrors,
  Validators
} from '@angular/forms';

import { CommonModule } from '@angular/common';
import { Router } from '@angular/router';
import { AuthService } from '../../service/auth.service';
import { UserService } from '../../service/user.service';

@Component({
  selector: 'app-change-password',
  standalone: true,
  imports: [CommonModule, ReactiveFormsModule],
  templateUrl: './change-password.html',
  styleUrls: ['./change-password.css']
})
export class ChangePassword {

  form!: FormGroup;

  submitted = false;
  loading = false;

  successMessage = '';
  errorMessage = '';

  constructor(
    private formBuilder: FormBuilder,
    private authService: AuthService,
    private router: Router,
    private userService: UserService
  ) {

    this.form = this.formBuilder.group({

      oldPassword: [
        '',
        Validators.required
      ],

      newPassword: [
        '',
        [
          Validators.required,
          Validators.minLength(12),
          Validators.maxLength(100),
          Validators.pattern(/^(?=.*[a-z])(?=.*[A-Z])(?=.*\d).+$/)
        ]
      ],

      confirmPassword: [
        '',
        Validators.required
      ]

    }, {
      validators: this.passwordMatchValidator
    });

  }

  // Provera da li se nova lozinka i potvrda lozinke poklapaju
  passwordMatchValidator(control: AbstractControl): ValidationErrors | null {

    const password = control.get('newPassword')?.value;
    const confirmPassword = control.get('confirmPassword')?.value;

    if (!password || !confirmPassword) {
      return null;
    }

    return password === confirmPassword
      ? null
      : { passwordMismatch: true };
  }

  // Provera da li nova lozinka sadrži malo slovo
  hasLowercase(): boolean {
    return /[a-z]/.test(this.form.get('newPassword')?.value || '');
  }

  // Provera da li nova lozinka sadrži veliko slovo
  hasUppercase(): boolean {
    return /[A-Z]/.test(this.form.get('newPassword')?.value || '');
  }

  // Provera da li nova lozinka sadrži cifru
  hasNumber(): boolean {
    return /\d/.test(this.form.get('newPassword')?.value || '');
  }

  // Provera minimalne dužine lozinke
  hasMinLength(): boolean {
    return (this.form.get('newPassword')?.value || '').length >= 12;
  }

  // Provera da li se lozinke poklapaju
  passwordsMatch(): boolean {

    const password = this.form.get('newPassword')?.value;
    const confirmPassword = this.form.get('confirmPassword')?.value;

    return !!password &&
      !!confirmPassword &&
      password === confirmPassword;
  }

  onSubmit(): void {

    this.submitted = true;

    this.successMessage = '';
    this.errorMessage = '';

    if (this.form.invalid) {
      this.form.markAllAsTouched();
      return;
    }

    this.loading = true;

    const { oldPassword, newPassword } = this.form.value;

    this.authService.changePassword(oldPassword, newPassword)
      .subscribe({

        next: () => {

          this.successMessage = 'Password successfully changed!';

          // Osvežavanje informacija o trenutno prijavljenom korisniku
          this.userService.getMyInfo().subscribe({

            next: (user) => {

              console.log('User information successfully refreshed:', user);

              this.loading = false;

              this.form.reset();
              this.submitted = false;

              // Preusmeravanje na početnu stranicu
              setTimeout(() => {
                this.router.navigate(['/home']);
              }, 3000);

            },

            error: (err) => {

              console.error('Error refreshing user information:', err);

              this.loading = false;

              this.errorMessage =
                'Password changed, but failed to refresh user information.';

            }

          });

        },

        error: (err) => {

          this.loading = false;

          if (err.status === 400) {

            this.errorMessage =
              'Invalid password data. Please check your new password.';

          } else if (err.status === 401) {

            this.errorMessage =
              'Your session has expired or your current password is incorrect.';

          } else if (err.status === 403) {

            this.errorMessage =
              'You are not authorized to change your password.';

          } else {

            this.errorMessage =
              'An error occurred while changing your password.';

          }

        }

      });

  }

}
