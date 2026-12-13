package io.hecate.auth.adapters

import io.hecate.auth.favicon.IconSourceFragment
import androidx.fragment.app.Fragment
import androidx.viewpager2.adapter.FragmentStateAdapter
import io.hecate.auth.activities.fragments.IconCustomFragment
import io.hecate.auth.activities.fragments.IconStandardFragment

class IconPickerPagerAdapter(fragment: Fragment, val size: Int)
    : FragmentStateAdapter(fragment) {

    private val iconStandardFragment = IconStandardFragment()
    private val iconCustomFragment = IconCustomFragment()

    override fun getItemCount(): Int {
        return size
    }

    override fun createFragment(position: Int): Fragment {
        return when (position) {
            1 -> iconCustomFragment
            2 -> IconSourceFragment.instance(android = false)
            3 -> IconSourceFragment.instance(android = true)
            else -> iconStandardFragment
        }
    }
}