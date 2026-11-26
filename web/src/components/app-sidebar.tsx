'use client'

import type * as React from 'react'
import { IconInnerShadowTop } from '@tabler/icons-react'

import { NavMain, type NavGroup } from '@/components/nav-main'
import { NavUser } from '@/components/nav-user'
import {
  Sidebar,
  SidebarContent,
  SidebarFooter,
  SidebarHeader,
  SidebarMenu,
  SidebarMenuButton,
  SidebarMenuItem,
} from '@/components/ui/sidebar'

export function AppSidebar({
  groups,
  activeId,
  onSelect,
  user,
  onOpenAccount,
  onLogout,
  ...props
}: {
  groups: NavGroup[]
  activeId: string
  onSelect: (id: string) => void
  user: { name: string; contact: string; initials: string }
  onOpenAccount: () => void
  onLogout: () => void
} & React.ComponentProps<typeof Sidebar>) {
  return (
    <Sidebar collapsible="offcanvas" {...props}>
      <SidebarHeader>
        <SidebarMenu>
          <SidebarMenuItem>
            <SidebarMenuButton
              asChild
              className="data-[slot=sidebar-menu-button]:p-1.5!"
            >
              <button type="button" onClick={() => onSelect('overview')}>
                <IconInnerShadowTop className="size-5!" />
                <span className="text-base font-semibold">Nova Inc.</span>
              </button>
            </SidebarMenuButton>
          </SidebarMenuItem>
        </SidebarMenu>
      </SidebarHeader>
      <SidebarContent>
        <NavMain groups={groups} activeId={activeId} onSelect={onSelect} />
      </SidebarContent>
      <SidebarFooter>
        <NavUser
          name={user.name}
          contact={user.contact}
          initials={user.initials}
          onOpenAccount={onOpenAccount}
          onLogout={onLogout}
        />
      </SidebarFooter>
    </Sidebar>
  )
}
