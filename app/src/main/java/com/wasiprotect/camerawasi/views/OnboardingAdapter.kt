package com.wasiprotect.camerawasi.views

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.wasiprotect.camerawasi.R

class OnboardingAdapter(
    private val pages: List<OnboardingFragment.OnboardingPage>,
    private val onActionClick: (position: Int) -> Unit
) : RecyclerView.Adapter<OnboardingAdapter.PageViewHolder>() {

    inner class PageViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val tvTitle: TextView = view.findViewById(R.id.onboard_title)
        val tvDesc: TextView = view.findViewById(R.id.onboard_desc)
        val btnAction: Button = view.findViewById(R.id.onboard_btn_action)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): PageViewHolder {
        val v = LayoutInflater.from(parent.context)
            .inflate(R.layout.onboarding_page, parent, false)
        return PageViewHolder(v)
    }

    override fun onBindViewHolder(holder: PageViewHolder, position: Int) {
        val p = pages[position]
        holder.tvTitle.text = p.title
        holder.tvDesc.text = p.description
        holder.btnAction.text = if (p.isLast) "Solicitar permisos" else "Siguiente"

        // Evitar usar 'position' directo por reciclado; obtener la posición actual del ViewHolder
        holder.btnAction.setOnClickListener {
            val pos = holder.bindingAdapterPosition
            if (pos != RecyclerView.NO_POSITION) {
                onActionClick(pos)
            }
        }
    }

    override fun getItemCount(): Int = pages.size
}
