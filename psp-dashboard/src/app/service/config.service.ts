import { Injectable } from '@angular/core';

@Injectable({
  providedIn: 'root'
})
export class ConfigService {

  private _api_url = 'https://localhost:8443/api';
  private _auth_url = 'https://localhost:8443/auth';
  private _user_url = this._api_url + '/user';

  private _user_profile_url = this._api_url + '/user/profile';

  private _login_url = this._auth_url + '/login';

  get user_profile_url(): string {
    return this._user_profile_url;
  }

  get login_url(): string {
    return this._login_url;
  }

  private _whoami_url = this._api_url + '/whoami';

  get whoami_url(): string {
    return this._whoami_url;
  }

  private _users_url = this._user_url + '/all';

  get users_url(): string {
    return this._users_url;
  }

  private _signup_url = this._auth_url + '/signup';

  get signup_url(): string {
    return this._signup_url;
  }

  private _logout_url = this._auth_url + '/logout';

  get logout_url(): string {
    return this._logout_url;
  }

  change_password_url = 'https://localhost:8443/auth/change-password';

  private _admin_client_url = this._api_url + '/admin/client';

  get admin_client_url(): string {
    return this._admin_client_url;
  }

  private _client_payment_methods_url = this._api_url + '/client/payment-methods';

  get client_payment_methods_url(): string {
    return this._client_payment_methods_url;
  }



}