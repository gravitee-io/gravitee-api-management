/*
 * Copyright (C) 2026 The Gravitee team (http://gravitee.io)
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
import {
    Badge,
    Button,
    DropdownMenu,
    DropdownMenuContent,
    DropdownMenuGroup,
    DropdownMenuItem,
    DropdownMenuLabel,
    DropdownMenuSeparator,
    DropdownMenuTrigger,
    Logo,
    SelectorDropdown,
    cn,
    type AppDefinition,
    type SelectorOption,
} from '@gravitee/graphene-core';
import { ChevronsUpDownIcon, ExternalLinkIcon } from '@gravitee/graphene-core/icons';
import { useId, type ComponentProps, type MouseEvent, type ReactNode } from 'react';

/** A product the organization does not have: the app switcher opens its overview, in a new tab. */
export interface OtherProduct {
    readonly key: string;
    readonly label: string;
    readonly description: string;
    readonly icon: ReactNode;
    readonly overviewUrl: string;
}

/** An app of the console; `plan` is the one the organization has it on, shown beside its name. */
export type ShellApp = AppDefinition & { readonly plan?: string };

interface ShellAppContextBarProps {
    /** The Gravitee logo that starts the path goes home. */
    readonly onLogoClick: () => void;
    readonly apps: readonly ShellApp[];
    /** An app the menu leaves out, though it is named while it is open. */
    readonly unlistedAppKey?: string;
    readonly otherProducts: readonly OtherProduct[];
    readonly activeAppKey: string;
    readonly onAppChange: (key: string) => void;
    readonly environments?: SelectorOption[];
    readonly activeEnvironmentKey: string;
    readonly onEnvironmentChange: (key: string) => void;
}

/**
 * Graphene's `AppContextBar`, with the products in two sections, "Your products" and "More from Gravitee", when the
 * organization does not have every product. Graphene's `AppSwitcher` has no sections, so its menu is composed here from
 * the same `DropdownMenu` parts and classes; with no other product, it reads as Graphene's.
 * It can go back to Graphene's once https://github.com/gravitee-io/gravitee-ui-graphene/issues/573 ships.
 *
 * Like Graphene's, it is a path at the start of the top bar: the Gravitee logo / the app / the environment, with a dot,
 * separated by thin slashes.
 */
export function ShellAppContextBar({
    onLogoClick,
    apps,
    unlistedAppKey,
    otherProducts,
    activeAppKey,
    onAppChange,
    environments,
    activeEnvironmentKey,
    onEnvironmentChange,
}: ShellAppContextBarProps) {
    const activeApp = apps.find(app => app.key === activeAppKey);
    const listedApps = apps.filter(app => app.key !== unlistedAppKey);
    const pinnedApps = listedApps.filter(app => app.pinned);
    const products = listedApps.filter(app => !app.pinned);
    const renderApp = (app: ShellApp) => (
        <AppItem
            key={app.key}
            app={app}
            isActive={app.key === activeAppKey}
            onSelect={() => {
                if (app.key !== activeAppKey) {
                    onAppChange(app.key);
                }
            }}
        />
    );

    return (
        <div className="flex shrink-0 items-center">
            <button type="button" onClick={onLogoClick} className="flex shrink-0 items-center rounded-md" aria-label="Gravitee home">
                <Logo />
            </button>
            <ThinSlash />
            <DropdownMenu>
                <DropdownMenuTrigger asChild>
                    <Button
                        variant="ghost"
                        size="sm"
                        className="gap-1.5 px-1.5 font-medium data-open:bg-accent data-open:text-accent-foreground"
                    >
                        <span className="flex size-4 shrink-0 items-center justify-center [&_svg]:size-4">{activeApp?.icon}</span>
                        <span className="max-w-48 truncate text-sm">{activeApp?.label ?? 'Select app'}</span>
                        <ChevronsUpDownIcon className="size-3 shrink-0 opacity-50" />
                    </Button>
                </DropdownMenuTrigger>
                <DropdownMenuContent side="bottom" align="start" className="w-[34rem] max-w-[calc(100vw-1rem)] p-1">
                    {pinnedApps.length > 0 && <div className="grid gap-0.5">{pinnedApps.map(renderApp)}</div>}
                    {pinnedApps.length > 0 && (products.length > 0 || otherProducts.length > 0) && <DropdownMenuSeparator />}
                    {otherProducts.length === 0 ? (
                        products.length > 0 && <div className="grid grid-cols-2 gap-0.5">{products.map(renderApp)}</div>
                    ) : (
                        <>
                            {products.length > 0 && (
                                <>
                                    <ProductSection label="Your products">{products.map(renderApp)}</ProductSection>
                                    <DropdownMenuSeparator />
                                </>
                            )}
                            <ProductSection label="More from Gravitee">
                                {otherProducts.map(product => (
                                    <OtherProductItem key={product.key} product={product} />
                                ))}
                            </ProductSection>
                        </>
                    )}
                </DropdownMenuContent>
            </DropdownMenu>
            {environments && environments.length > 0 && <ThinSlash />}
            {environments && environments.length > 0 && (
                <EnvironmentSelector
                    environments={environments}
                    activeEnvironmentKey={activeEnvironmentKey}
                    onEnvironmentChange={onEnvironmentChange}
                />
            )}
        </div>
    );
}

/** A thin slanted slash, lighter than a typed "/": it separates the path's parts without competing with them. */
function ThinSlash() {
    return (
        <svg viewBox="0 0 16 24" className="h-6 w-4 shrink-0 text-border" aria-hidden>
            <path d="M10 6 6 18" stroke="currentColor" strokeWidth="1.25" strokeLinecap="round" fill="none" />
        </svg>
    );
}

function ProductSection({ label, children }: { readonly label: string; readonly children: ReactNode }) {
    const labelId = useId();
    return (
        <DropdownMenuGroup aria-labelledby={labelId}>
            <DropdownMenuLabel id={labelId}>{label}</DropdownMenuLabel>
            <div className="grid grid-cols-2 gap-0.5">{children}</div>
        </DropdownMenuGroup>
    );
}

function AppItem({ app, isActive, onSelect }: { readonly app: ShellApp; readonly isActive: boolean; readonly onSelect: () => void }) {
    const pinned = app.pinned === true;
    const content = (
        <>
            <span
                className={cn(
                    'flex shrink-0 items-center justify-center [&_svg]:size-5',
                    pinned ? 'h-5 w-8' : 'size-8 rounded-md bg-muted/50',
                )}
                aria-hidden="true"
            >
                {app.icon}
            </span>
            <div className="flex min-w-0 flex-col gap-0.5">
                <span className={cn('truncate text-sm', isActive ? 'font-semibold' : 'font-medium')}>{app.label}</span>
                {!pinned && app.description && <span className="truncate text-xs text-muted-foreground">{app.description}</span>}
            </div>
            {app.plan && (
                <Badge variant="outline" className="ml-auto">
                    {app.plan}
                </Badge>
            )}
        </>
    );
    const itemProps = {
        onSelect,
        className: cn(
            'cursor-pointer gap-2.5 rounded-lg px-2',
            pinned ? 'py-1.5' : 'py-2',
            isActive ? 'bg-accent' : 'focus:bg-muted/50 focus:text-foreground',
        ),
        'aria-current': isActive ? ('true' as const) : undefined,
    };

    if (app.href === undefined) {
        return <DropdownMenuItem {...itemProps}>{content}</DropdownMenuItem>;
    }
    return (
        <DropdownMenuItem asChild {...itemProps}>
            <MenuLink href={app.href}>{content}</MenuLink>
        </DropdownMenuItem>
    );
}

function isPlainLeftClick(event: MouseEvent): boolean {
    return event.button === 0 && !event.metaKey && !event.ctrlKey && !event.shiftKey && !event.altKey && !event.defaultPrevented;
}

function isOnConsoleOrigin(href: string): boolean {
    return new URL(href, window.location.href).origin === window.location.origin;
}

/**
 * Behaves as the links of Graphene's menus, which Graphene does not export: a plain click selects the item without
 * following the link, while a modified click, or cmd/ctrl/shift+Enter, opens it in a new tab. cmd/ctrl/shift+Enter opens
 * only a link on the console's own origin; on any other, it selects the item, as Enter does.
 */
function MenuLink({ href, onClick, onKeyDown, children, ...props }: ComponentProps<'a'> & { readonly href: string }) {
    return (
        <a
            href={href}
            {...props}
            onClick={event => {
                if (onClick && isPlainLeftClick(event)) {
                    onClick(event);
                    event.preventDefault();
                }
            }}
            onKeyDown={event => {
                const isEnter = event.key === 'Enter';
                const hasModifier = event.metaKey || event.ctrlKey || event.shiftKey;
                const isModifiedEnter = isEnter && hasModifier;
                // window.open runs a javascript: URL, which React only blocks in the rendered href.
                if (isModifiedEnter && isOnConsoleOrigin(href)) {
                    event.preventDefault();
                    window.open(href, '_blank', 'noopener');
                }
                onKeyDown?.(event);
            }}
        >
            {children}
        </a>
    );
}

function OtherProductItem({ product }: { readonly product: OtherProduct }) {
    return (
        <DropdownMenuItem asChild className="cursor-pointer gap-2.5 rounded-lg px-2 py-2 focus:bg-muted/50 focus:text-foreground">
            <a
                href={product.overviewUrl}
                target="_blank"
                rel="noopener noreferrer"
                aria-label={`${product.label}, opens its overview in a new tab`}
            >
                <span className="flex size-8 shrink-0 items-center justify-center rounded-md bg-muted/50 [&_svg]:size-5" aria-hidden="true">
                    {product.icon}
                </span>
                <span className="flex min-w-0 flex-1 flex-col gap-0.5">
                    <span className="truncate text-sm font-medium">{product.label}</span>
                    <span className="truncate text-xs text-muted-foreground">{product.description}</span>
                </span>
                <ExternalLinkIcon aria-hidden="true" className="size-3.5 shrink-0 text-muted-foreground" />
            </a>
        </DropdownMenuItem>
    );
}

function EnvironmentSelector({
    environments,
    activeEnvironmentKey,
    onEnvironmentChange,
}: {
    readonly environments: SelectorOption[];
    readonly activeEnvironmentKey: string;
    readonly onEnvironmentChange: (key: string) => void;
}) {
    const activeEnvironment = environments.find(environment => environment.key === activeEnvironmentKey);
    return (
        <SelectorDropdown
            options={environments}
            activeKey={activeEnvironmentKey}
            onChange={onEnvironmentChange}
            side="bottom"
            align="start"
        >
            <Button
                variant="ghost"
                size="sm"
                className="gap-1.5 px-1.5 font-medium"
                title={activeEnvironment?.label}
                aria-label={activeEnvironment ? `Switch environment (current: ${activeEnvironment.label})` : undefined}
            >
                <span className="size-2 rounded-full bg-success" aria-hidden />
                {activeEnvironment?.label ?? 'Select environment'}
                <ChevronsUpDownIcon className="size-3 shrink-0 opacity-50" />
            </Button>
        </SelectorDropdown>
    );
}
