/*
 * Copyright (C) 2024 The Gravitee team (http://gravitee.io)
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *         http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';

import { NotFoundComponent } from './not-found.component';
import { CurrentUserService } from '../../services/current-user.service';
import { AppTestingModule } from '../../testing/app-testing.module';

describe('NotFoundComponent', () => {
  let fixture: ComponentFixture<NotFoundComponent>;

  const init = async (isAuthenticated: boolean) => {
    await TestBed.configureTestingModule({
      imports: [NotFoundComponent, AppTestingModule],
      providers: [provideRouter([]), { provide: CurrentUserService, useValue: { isUserAuthenticated: signal(isAuthenticated) } }],
    }).compileComponents();

    fixture = TestBed.createComponent(NotFoundComponent);
    fixture.detectChanges();
  };

  const message = (): string => fixture.nativeElement.querySelector('[data-testid="not-found-message"]').textContent;

  it('should tell a signed-out visitor that signing in may reveal the content', async () => {
    await init(false);

    expect(message()).toContain('Page not found. Sign in to view this content');
  });

  it('should keep the generic message for a signed-in user', async () => {
    await init(true);

    expect(message()).toContain("doesn't exist or has been moved");
    expect(message()).not.toContain('Sign in to view this content');
  });
});
